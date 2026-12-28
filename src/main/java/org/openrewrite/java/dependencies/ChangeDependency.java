/*
 * Copyright 2023 the original author or authors.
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

import com.fasterxml.jackson.annotation.JsonCreator;
import lombok.AccessLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.gradle.marker.GradleDependencyConfiguration;
import org.openrewrite.gradle.marker.GradleProject;
import org.openrewrite.maven.ChangeDependencyGroupIdAndArtifactId;
import org.openrewrite.maven.MavenIsoVisitor;
import org.openrewrite.maven.table.MavenMetadataFailures;
import org.openrewrite.maven.tree.Dependency;
import org.openrewrite.maven.tree.ManagedDependency;
import org.openrewrite.maven.tree.MavenResolutionResult;
import org.openrewrite.maven.tree.ResolvedPom;
import org.openrewrite.xml.tree.Xml;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static java.util.Objects.requireNonNull;
import static org.openrewrite.internal.StringUtils.matchesGlob;

@EqualsAndHashCode(callSuper = false)
@Getter
public class ChangeDependency extends ScanningRecipe<ChangeDependency.Accumulator> {
    // Populated by the Gradle and Maven delegates. Listed here so that getDataTableDescriptors() advertises it
    private final transient MavenMetadataFailures metadataFailures = new MavenMetadataFailures(this);

    @Option(displayName = "Old group ID",
            description = "The old group ID to replace. The group ID is the first part of a dependency coordinate `com.google.guava:guava:VERSION`. Supports glob expressions.",
            example = "org.openrewrite.recipe")
    private final String oldGroupId;

    @Option(displayName = "Old artifact ID",
            description = "The old artifact ID to replace. The artifact ID is the second part of a dependency coordinate `com.google.guava:guava:VERSION`. Supports glob expressions.",
            example = "rewrite-testing-frameworks")
    private final String oldArtifactId;

    @Option(displayName = "New group ID",
            description = "The new group ID to use. Defaults to the existing group ID.",
            example = "corp.internal.openrewrite.recipe",
            required = false)
    @Nullable
    private final String newGroupId;

    @Option(displayName = "New artifact ID",
            description = "The new artifact ID to use. Defaults to the existing artifact ID.",
            example = "rewrite-testing-frameworks",
            required = false)
    @Nullable
    private final String newArtifactId;

    @Option(displayName = "New version",
            description = "An exact version number or node-style semver selector used to select the version number.",
            example = "29.x",
            required = false)
    @Nullable
    private final String newVersion;

    @Option(displayName = "Version pattern",
            description = "Allows version selection to be extended beyond the original Node Semver semantics. So for example, " +
                          "setting `newVersion` to \"25-29\" can be paired with a metadata pattern of \"-jre\" to select Guava 29.0-jre.",
            example = "-jre",
            required = false)
    @Nullable
    private final String versionPattern;

    @Option(displayName = "Override managed version",
            description = "Explicitly set the version on the new dependency, even when its version is managed. " +
                          "For Maven, this applies when the new dependency has a managed version. " +
                          "For Gradle, this applies when the old dependency has no declared version, regardless of whether the new dependency is managed. " +
                          "The default for this flag is `false`.",
            required = false)
    @Nullable
    private final Boolean overrideManagedVersion;

    @Option(displayName = "Update dependency management",
            description = "Also update the dependency management section. The default for this flag is `true`.",
            required = false)
    @Nullable
    private final Boolean changeManagedDependency;

    @Option(displayName = "Change plugin dependencies",
            description = "For Maven only, also change dependencies declared inside Maven plugins. Defaults to `true`.",
            required = false)
    @Nullable
    private final Boolean changePluginDependencies;

    @Option(displayName = "Family pattern",
            description = "A pattern, applied to group IDs, used to determine which other dependencies of the build the new " +
                          "dependency should have its version aligned with. Where the build declares one, the new dependency " +
                          "takes the version of the highest in place of `newVersion`. In Maven, that is the version property " +
                          "of its declaration or of the dependency management entry that manages it, when the module can read " +
                          "that property. Where the new artifact has no release at that version, it takes its newest release " +
                          "of the same major and minor version. Accepts `*` as a wildcard character.",
            example = "com.fasterxml.jackson*",
            required = false)
    @Nullable
    private final String familyPattern;

    public ChangeDependency(String oldGroupId, String oldArtifactId, @Nullable String newGroupId, @Nullable String newArtifactId,
                            @Nullable String newVersion, @Nullable String versionPattern, @Nullable Boolean overrideManagedVersion,
                            @Nullable Boolean changeManagedDependency) {
        this(oldGroupId, oldArtifactId, newGroupId, newArtifactId, newVersion, versionPattern,
                overrideManagedVersion, changeManagedDependency, null, null);
    }

    public ChangeDependency(String oldGroupId, String oldArtifactId, @Nullable String newGroupId, @Nullable String newArtifactId,
                            @Nullable String newVersion, @Nullable String versionPattern, @Nullable Boolean overrideManagedVersion,
                            @Nullable Boolean changeManagedDependency, @Nullable Boolean changePluginDependencies) {
        this(oldGroupId, oldArtifactId, newGroupId, newArtifactId, newVersion, versionPattern,
                overrideManagedVersion, changeManagedDependency, changePluginDependencies, null);
    }

    @JsonCreator
    public ChangeDependency(String oldGroupId, String oldArtifactId, @Nullable String newGroupId, @Nullable String newArtifactId,
                            @Nullable String newVersion, @Nullable String versionPattern, @Nullable Boolean overrideManagedVersion,
                            @Nullable Boolean changeManagedDependency, @Nullable Boolean changePluginDependencies,
                            @Nullable String familyPattern) {
        this.oldGroupId = oldGroupId;
        this.oldArtifactId = oldArtifactId;
        this.newGroupId = newGroupId;
        this.newArtifactId = newArtifactId;
        this.newVersion = newVersion;
        this.versionPattern = versionPattern;
        this.overrideManagedVersion = overrideManagedVersion;
        this.changeManagedDependency = changeManagedDependency;
        this.changePluginDependencies = changePluginDependencies;
        this.familyPattern = familyPattern;
    }

    final String displayName = "Change Gradle or Maven dependency";

    final String description = "Change the group ID, artifact ID, and/or the version of a specified Gradle or Maven dependency.";

    @Override
    public String getInstanceNameSuffix() {
        // Null when rendering the descriptor of an unconfigured recipe
        if (oldGroupId == null || oldArtifactId == null) {
            return "";
        }
        return String.format("`%s:%s`", oldGroupId, oldArtifactId);
    }

    @Override
    public Validated<Object> validate() {
        return super.validate()
                .and(getGradleChangeDependency().validate())
                .and(getMavenChangeDependency().validate());
    }

    @Override
    public Accumulator getInitialValue(ExecutionContext ctx) {
        return new Accumulator(
                getMavenChangeDependency().getInitialValue(ctx),
                getGradleChangeDependency().getInitialValue(ctx)
        );
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Accumulator acc) {
        TreeVisitor<?, ExecutionContext> mavenScanner = getMavenChangeDependency().getScanner(acc.mavenAccumulator);
        TreeVisitor<?, ExecutionContext> gradleScanner = getGradleChangeDependency().getScanner(acc.gradleAccumulator);
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public boolean isAcceptable(SourceFile sourceFile, ExecutionContext ctx) {
                return mavenScanner.isAcceptable(sourceFile, ctx) || gradleScanner.isAcceptable(sourceFile, ctx);
            }

            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                SourceFile s = (SourceFile) requireNonNull(tree);
                if (gradleScanner.isAcceptable(s, ctx)) {
                    return gradleScanner.visit(tree, ctx);
                }
                if (mavenScanner.isAcceptable(s, ctx)) {
                    return mavenScanner.visit(tree, ctx);
                }
                return tree;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Accumulator acc) {
        TreeVisitor<?, ExecutionContext> mavenVisitor = getMavenChangeDependency().getVisitor(acc.mavenAccumulator);
        TreeVisitor<?, ExecutionContext> gradleVisitor = getGradleChangeDependency().getVisitor(acc.gradleAccumulator);
        Pattern family = familyPattern == null ? null : DependencyFamily.compile(familyPattern);
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public boolean isAcceptable(SourceFile sourceFile, ExecutionContext ctx) {
                return mavenVisitor.isAcceptable(sourceFile, ctx) || gradleVisitor.isAcceptable(sourceFile, ctx);
            }

            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (!(tree instanceof SourceFile)) {
                    return tree;
                }
                SourceFile s = (SourceFile) tree;
                if (gradleVisitor.isAcceptable(s, ctx)) {
                    String familyVersion = family == null ? null : gradleFamilyVersion(s, family, ctx);
                    s = (SourceFile) (familyVersion == null ? gradleVisitor : familyVisitor(gradleVariant(familyVersion), s, ctx))
                            .visitNonNull(s, ctx);
                }
                if (mavenVisitor.isAcceptable(s, ctx)) {
                    String familyVersion = family == null ? null : mavenFamilyVersion(s, family, ctx);
                    if (familyVersion == null) {
                        s = (SourceFile) mavenVisitor.visitNonNull(s, ctx);
                    } else {
                        // The delegate takes a version, not a property, so write the property in place of the version it resolves to
                        String resolved = requireNonNull(s.getMarkers().findFirst(MavenResolutionResult.class).orElseThrow(IllegalStateException::new)
                                .getPom().getValue(familyVersion));
                        SourceFile changed = (SourceFile) familyVisitor(mavenVariant(resolved), s, ctx).visitNonNull(s, ctx);
                        if (changed != s && !familyVersion.equals(resolved)) {
                            changed = (SourceFile) new WriteVersionProperty(resolved, familyVersion).visitNonNull(changed, ctx);
                        }
                        s = changed;
                    }
                }
                return s;
            }
        };
    }

    /**
     * The visitor of a delegate that writes the family's version, having scanned the build file it is about to visit.
     */
    private static <A> TreeVisitor<?, ExecutionContext> familyVisitor(ScanningRecipe<A> variant, SourceFile s, ExecutionContext ctx) {
        A acc = variant.getInitialValue(ctx);
        TreeVisitor<?, ExecutionContext> scanner = variant.getScanner(acc);
        if (scanner.isAcceptable(s, ctx)) {
            scanner.visit(s, ctx, new Cursor(null, Cursor.ROOT_VALUE));
        }
        return variant.getVisitor(acc);
    }

    private @Nullable String mavenFamilyVersion(SourceFile s, Pattern family, ExecutionContext ctx) {
        MavenResolutionResult mrr = s.getMarkers().findFirst(MavenResolutionResult.class).orElse(null);
        if (mrr == null || !declaresOldDependency(mrr.getPom())) {
            return null;
        }
        String newGroup = newGroupId == null ? oldGroupId : newGroupId;
        String newArtifact = newArtifactId == null ? oldArtifactId : newArtifactId;
        if (isGlob(newGroup) || isGlob(newArtifact)) {
            return null;
        }
        return DependencyFamily.mavenVersion(mrr, family, newGroup, newArtifact, this::isOldDependency, ctx);
    }

    private @Nullable String gradleFamilyVersion(SourceFile s, Pattern family, ExecutionContext ctx) {
        GradleProject gp = s.getMarkers().findFirst(GradleProject.class).orElse(null);
        if (gp == null) {
            return null;
        }
        String newGroup = newGroupId == null ? oldGroupId : newGroupId;
        String newArtifact = newArtifactId == null ? oldArtifactId : newArtifactId;
        if (isGlob(newGroup) || isGlob(newArtifact)) {
            return null;
        }
        boolean declaresOld = false;
        for (GradleDependencyConfiguration configuration : gp.getConfigurations()) {
            for (Dependency d : configuration.getRequested()) {
                declaresOld |= isOldDependency(d.getGroupId(), d.getArtifactId());
            }
        }
        if (!declaresOld) {
            return null;
        }
        return DependencyFamily.gradleVersion(gp, family, newGroup, newArtifact, this::isOldDependency, ctx);
    }

    /**
     * Writes a version property in place of the version it resolves to, on the declarations of the new dependency.
     */
    @RequiredArgsConstructor
    private class WriteVersionProperty extends MavenIsoVisitor<ExecutionContext> {
        private final String version;
        private final String property;

        @Override
        public Xml.Tag visitTag(Xml.Tag tag, ExecutionContext ctx) {
            Xml.Tag t = super.visitTag(tag, ctx);
            String newGroup = newGroupId == null ? oldGroupId : newGroupId;
            String newArtifact = newArtifactId == null ? oldArtifactId : newArtifactId;
            if ((isDependencyTag(newGroup, newArtifact) || isManagedDependencyTag(newGroup, newArtifact)) &&
                version.equals(t.getChildValue("version").orElse(null))) {
                t = t.withChildValue("version", property);
                maybeUpdateModel();
            }
            return t;
        }
    }

    private boolean declaresOldDependency(ResolvedPom pom) {
        for (Dependency d : pom.getRequestedDependencies()) {
            if (isOldDependency(pom.getValue(d.getGroupId()), pom.getValue(d.getArtifactId()))) {
                return true;
            }
        }
        for (ManagedDependency m : pom.getRequested().getDependencyManagement()) {
            if (isOldDependency(pom.getValue(m.getGroupId()), pom.getValue(m.getArtifactId()))) {
                return true;
            }
        }
        return false;
    }

    private boolean isOldDependency(@Nullable String groupId, @Nullable String artifactId) {
        return matchesGlob(groupId, oldGroupId) && matchesGlob(artifactId, oldArtifactId);
    }

    private static boolean isGlob(String s) {
        return s.contains("*") || s.contains("?");
    }

    @Getter(AccessLevel.NONE)
    private final transient Map<String, ChangeDependencyGroupIdAndArtifactId> mavenVariants = new ConcurrentHashMap<>();

    @Getter(AccessLevel.NONE)
    private final transient Map<String, org.openrewrite.gradle.ChangeDependency> gradleVariants = new ConcurrentHashMap<>();

    private ChangeDependencyGroupIdAndArtifactId mavenVariant(String version) {
        return mavenVariants.computeIfAbsent(version, v -> new ChangeDependencyGroupIdAndArtifactId(
                oldGroupId, oldArtifactId, newGroupId, newArtifactId,
                v, null, overrideManagedVersion, changeManagedDependency, changePluginDependencies));
    }

    private org.openrewrite.gradle.ChangeDependency gradleVariant(String version) {
        return gradleVariants.computeIfAbsent(version, v -> new org.openrewrite.gradle.ChangeDependency(
                oldGroupId, oldArtifactId, newGroupId, newArtifactId,
                v, null, overrideManagedVersion, changeManagedDependency));
    }

    @Getter(AccessLevel.NONE)
    private final transient AtomicReference<ChangeDependencyGroupIdAndArtifactId> mavenDelegate = new AtomicReference<>();

    @Getter(AccessLevel.NONE)
    private final transient AtomicReference<org.openrewrite.gradle.ChangeDependency> gradleDelegate = new AtomicReference<>();

    ChangeDependencyGroupIdAndArtifactId getMavenChangeDependency() {
        ChangeDependencyGroupIdAndArtifactId recipe = mavenDelegate.get();
        if (recipe == null) {
            recipe = new ChangeDependencyGroupIdAndArtifactId(
                    oldGroupId, oldArtifactId, newGroupId, newArtifactId,
                    newVersion, versionPattern, overrideManagedVersion, changeManagedDependency, changePluginDependencies);
            mavenDelegate.set(recipe);
        }
        return recipe;
    }

    org.openrewrite.gradle.ChangeDependency getGradleChangeDependency() {
        org.openrewrite.gradle.ChangeDependency recipe = gradleDelegate.get();
        if (recipe == null) {
            recipe = new org.openrewrite.gradle.ChangeDependency(
                    oldGroupId, oldArtifactId, newGroupId, newArtifactId,
                    newVersion, versionPattern, overrideManagedVersion, changeManagedDependency);
            gradleDelegate.set(recipe);
        }
        return recipe;
    }

    @Data
    public static final class Accumulator {
        private final ChangeDependencyGroupIdAndArtifactId.Accumulator mavenAccumulator;
        private final org.openrewrite.gradle.ChangeDependency.Accumulator gradleAccumulator;
    }
}
