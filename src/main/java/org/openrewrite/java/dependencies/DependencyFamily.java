/*
 * Copyright 2026 the original author or authors.
 * <p>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * https://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.openrewrite.java.dependencies;

import org.jspecify.annotations.Nullable;
import org.openrewrite.ExecutionContext;
import org.openrewrite.gradle.marker.GradleDependencyConfiguration;
import org.openrewrite.gradle.marker.GradleProject;
import org.openrewrite.maven.MavenDownloadingException;
import org.openrewrite.maven.MavenExecutionContextView;
import org.openrewrite.maven.MavenSettings;
import org.openrewrite.maven.internal.MavenPomDownloader;
import org.openrewrite.maven.tree.*;

import java.util.List;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;

/**
 * Finds the version a dependency should take to line up with the other members of its family: the dependencies of
 * a build whose group IDs match a pattern.
 */
final class DependencyFamily {

    private DependencyFamily() {
    }

    static Pattern compile(String familyPattern) {
        StringBuilder regex = new StringBuilder();
        for (String part : familyPattern.split("\\*", -1)) {
            if (regex.length() > 0) {
                regex.append(".*");
            }
            regex.append(Pattern.quote(part));
        }
        return Pattern.compile(regex.toString());
    }

    /**
     * The version of {@code groupId:artifactId} that lines up with the family in a Maven module, written as the
     * family writes it: the version property of the family member's declaration, or of the dependency management
     * entry that manages it, when the module can read that property, and the resolved version otherwise.
     * When {@code groupId:artifactId} has no release at the family's version, the newest release of the same
     * major and minor version, such as {@code 2.21} beside {@code 2.21.0}.
     *
     * @param excluded dependencies that don't count as family members, given their group and artifact IDs.
     * @return {@code null} when the module has no family member, or the artifact has no release in the
     * family's major and minor version.
     */
    static @Nullable String mavenVersion(MavenResolutionResult mrr, Pattern family,
                                         String groupId, String artifactId,
                                         BiPredicate<String, String> excluded, ExecutionContext ctx) {
        ResolvedPom pom = mrr.getPom();
        String resolved = null;
        String expression = null;
        for (List<ResolvedDependency> dependencies : mrr.getDependencies().values()) {
            for (ResolvedDependency d : dependencies) {
                if (!d.isDirect() || !isMember(d.getGroupId(), d.getArtifactId(), family, groupId, artifactId, excluded) ||
                    resolved != null && new Version(d.getVersion()).compareTo(new Version(resolved)) <= 0) {
                    continue;
                }
                resolved = d.getVersion();
                String requested = d.getRequested().getVersion();
                expression = requested == null ?
                        managedVersionExpression(pom, d.getGroupId(), d.getArtifactId()) :
                        readable(pom, requested);
            }
        }
        if (resolved == null) {
            for (ResolvedManagedDependency m : pom.getDependencyManagement()) {
                if (m.getVersion() == null || !isMember(m.getGroupId(), m.getArtifactId(), family, groupId, artifactId, excluded) ||
                    resolved != null && new Version(m.getVersion()).compareTo(new Version(resolved)) <= 0) {
                    continue;
                }
                resolved = m.getVersion();
                expression = m.getRequestedBom() == null ? readable(pom, m.getRequested().getVersion()) : null;
            }
        }
        if (resolved == null) {
            return null;
        }
        MavenExecutionContextView mctx = MavenExecutionContextView.view(ctx);
        MavenSettings settings = mctx.effectiveSettings(mrr);
        List<String> activeProfiles = settings == null || settings.getActiveProfiles() == null ? null :
                settings.getActiveProfiles().getActiveProfiles();
        return align(groupId, artifactId, resolved, expression == null ? resolved : expression,
                new MavenPomDownloader(mrr.getProjectPoms(), ctx, settings, activeProfiles), pom.getRepositories());
    }

    /**
     * The version of {@code groupId:artifactId} that lines up with the family in a Gradle project: the highest
     * version any configuration resolves for a family member it declares, or, when {@code groupId:artifactId}
     * has no release at that version, the newest release of the same major and minor version.
     *
     * @return {@code null} when the project has no family member, or the artifact has no release in the
     * family's major and minor version.
     */
    static @Nullable String gradleVersion(GradleProject gp, Pattern family, String groupId, String artifactId,
                                          BiPredicate<String, String> excluded, ExecutionContext ctx) {
        String resolved = null;
        for (GradleDependencyConfiguration configuration : gp.getConfigurations()) {
            if (!configuration.isCanBeResolved()) {
                continue;
            }
            for (ResolvedDependency d : configuration.getDirectResolved()) {
                if (isMember(d.getGroupId(), d.getArtifactId(), family, groupId, artifactId, excluded) &&
                    (resolved == null || new Version(d.getVersion()).compareTo(new Version(resolved)) > 0)) {
                    resolved = d.getVersion();
                }
            }
        }
        if (resolved == null) {
            return null;
        }
        return align(groupId, artifactId, resolved, resolved, new MavenPomDownloader(ctx), gp.getMavenRepositories());
    }

    private static boolean isMember(@Nullable String memberGroupId, String memberArtifactId, Pattern family,
                                    String groupId, String artifactId, BiPredicate<String, String> excluded) {
        return memberGroupId != null &&
               family.matcher(memberGroupId).matches() &&
               !(groupId.equals(memberGroupId) && artifactId.equals(memberArtifactId)) &&
               !excluded.test(memberGroupId, memberArtifactId);
    }

    /**
     * The version expression of the dependency management entry that manages a dependency, when it is declared in
     * the module or one of its parents, rather than imported from a BOM.
     */
    private static @Nullable String managedVersionExpression(ResolvedPom pom, String groupId, String artifactId) {
        for (ResolvedManagedDependency m : pom.getDependencyManagement()) {
            if (groupId.equals(m.getGroupId()) && artifactId.equals(m.getArtifactId())) {
                return m.getRequestedBom() == null ? readable(pom, m.getRequested().getVersion()) : null;
            }
        }
        return null;
    }

    /**
     * The expression, when every property in it resolves in the module.
     */
    private static @Nullable String readable(ResolvedPom pom, @Nullable String expression) {
        if (expression == null) {
            return null;
        }
        String value = pom.getValue(expression);
        return value == null || value.contains("${") ? null : expression;
    }

    private static @Nullable String align(String groupId, String artifactId, String resolved, String expression,
                                          MavenPomDownloader downloader, List<MavenRepository> repositories) {
        List<String> versions;
        try {
            versions = downloader.downloadMetadata(new GroupArtifact(groupId, artifactId), null, repositories)
                    .getVersioning().getVersions();
        } catch (MavenDownloadingException e) {
            // Without metadata, assume the family's version exists, as a family normally releases together
            return expression;
        }
        if (versions.isEmpty() || versions.contains(resolved)) {
            return expression;
        }
        String majorMinor = majorMinor(resolved);
        if (majorMinor == null) {
            return null;
        }
        String best = null;
        for (String v : versions) {
            if (!v.endsWith("-SNAPSHOT") && majorMinor.equals(majorMinor(v)) &&
                (best == null || new Version(v).compareTo(new Version(best)) > 0)) {
                best = v;
            }
        }
        return best;
    }

    private static @Nullable String majorMinor(String version) {
        String[] parts = version.split("[.\\-]", 3);
        if (parts.length < 2 || !isNumber(parts[0]) || !isNumber(parts[1])) {
            return null;
        }
        return parts[0] + '.' + parts[1];
    }

    private static boolean isNumber(String s) {
        if (s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
