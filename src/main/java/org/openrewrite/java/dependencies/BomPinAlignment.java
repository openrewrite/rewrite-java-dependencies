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
import org.openrewrite.gradle.attributes.Category;
import org.openrewrite.gradle.marker.GradleDependencyConfiguration;
import org.openrewrite.gradle.marker.GradleProject;
import org.openrewrite.gradle.marker.SpringDependencyManagementPlugin;
import org.openrewrite.gradle.trait.GradleDependency;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;
import org.openrewrite.maven.MavenDownloadingException;
import org.openrewrite.maven.internal.MavenPomDownloader;
import org.openrewrite.maven.tree.*;
import org.openrewrite.semver.Semver;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.emptyList;

final class BomPinAlignment {
    private BomPinAlignment() {
    }

    static boolean hasVersionBlock(GradleDependency dependency) {
        AtomicBoolean found = new AtomicBoolean();
        new JavaIsoVisitor<AtomicBoolean>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, AtomicBoolean versionBlock) {
                if ("version".equals(method.getSimpleName()) &&
                        method.getArguments().stream().anyMatch(J.Lambda.class::isInstance)) {
                    versionBlock.set(true);
                }
                return super.visitMethodInvocation(method, versionBlock);
            }
        }.visit(dependency.getTree(), found);
        return found.get();
    }

    static @Nullable String managedVersion(GradleProject project, String configurationName, Dependency requested,
                                          ExecutionContext ctx) throws MavenDownloadingException {
        GradleDependencyConfiguration configuration = project.getConfiguration(configurationName);
        if (configuration == null) {
            return null;
        }
        if (configuration.isCanBeResolved()) {
            return managedVersion(project, configuration, requested, ctx);
        }
        String floor = null;
        boolean hasConsumer = false;
        for (GradleDependencyConfiguration consumer : project.configurationsExtendingFrom(configuration, true)) {
            if (!consumer.isCanBeResolved()) {
                continue;
            }
            hasConsumer = true;
            String version = managedVersion(project, consumer, requested, ctx);
            if (version == null || floor != null && !floor.equals(version)) {
                return null;
            }
            floor = version;
        }
        return hasConsumer ? floor : managedVersion(project, configuration, requested, ctx);
    }

    private static @Nullable String managedVersion(GradleProject project, GradleDependencyConfiguration configuration, Dependency requested,
                                                   ExecutionContext ctx) throws MavenDownloadingException {
        List<GradleDependencyConfiguration> configurations = new ArrayList<>(configuration.allExtendsFrom());
        configurations.add(configuration);
        Set<GroupArtifactVersion> platforms = new LinkedHashSet<>();
        configurations.forEach(conf -> conf.getRequested().forEach(dependency -> {
            if (dependency.findAttribute(Category.class).filter(Category::isBom).isPresent()) {
                platforms.add(dependency.getGav());
            }
        }));

        Set<String> managed = versionsFromBoms(project, requested, platforms, ctx);
        SpringDependencyManagementPlugin spring = project.getSpringDependencyManagementPlugin();
        if (spring != null) {
            String recorded = spring.getManagedVersions().get(requested.getGroupId() + ":" + requested.getArtifactId());
            if (recorded != null) {
                // The extension can also report explicit management. Require independent evidence from its imports.
                Set<String> fromImports = versionsFromBoms(project, requested, spring.getImportedBoms(), ctx);
                if (fromImports.size() != 1 || !fromImports.contains(recorded)) {
                    return null;
                }
                if (managed.isEmpty()) {
                    // The model's inferred Gradle constraints can reflect how Spring resolved the old pin.
                    return recorded;
                }
                managed.add(recorded);
            }
        }
        if (managed.size() != 1) {
            return null;
        }

        String version = managed.iterator().next();
        boolean competingConstraint = configurations.stream().flatMap(conf -> conf.getConstraints().stream())
                .anyMatch(constraint -> Objects.equals(constraint.getGroupId(), requested.getGroupId()) &&
                        Objects.equals(constraint.getArtifactId(), requested.getArtifactId()) &&
                        !Objects.equals(constraint.approximateEffectiveVersion(), version));
        return competingConstraint ? null : version;
    }

    private static Set<String> versionsFromBoms(GradleProject project, Dependency dependency,
                                                Iterable<GroupArtifactVersion> boms, ExecutionContext ctx)
            throws MavenDownloadingException {
        MavenPomDownloader downloader = new MavenPomDownloader(ctx);
        Set<String> managed = new LinkedHashSet<>();
        for (GroupArtifactVersion bom : boms) {
            ResolvedPom pom = downloader.download(bom, null, null, project.getMavenRepositories())
                    .resolve(emptyList(), downloader, ctx);
            ResolvedManagedDependency entry = pom.getManagedDependency(dependency.getGroupId(), dependency.getArtifactId(),
                    dependency.getType(), dependency.getClassifier());
            if (entry != null && isConcreteVersion(entry.getVersion())) {
                managed.add(entry.getVersion());
            }
        }
        return managed;
    }

    static boolean isConcreteVersion(@Nullable String version) {
        return version != null && Semver.isVersion(version) && !version.contains("${") &&
                !version.contains("+") && !version.contains("[") && !version.contains("(");
    }

    /** Account for requests whose syntax is opaque to the dependency trait, such as catalog aliases. */
    static void retainUneditedRequests(GradleProject project,
            Map<String, Map<GroupArtifactVersion, Set<@Nullable String>>> edits) {
        for (GradleDependencyConfiguration configuration : project.getConfigurations()) {
            Set<GroupArtifactVersion> inherited = new HashSet<>();
            for (GradleDependencyConfiguration parent : configuration.getExtendsFrom()) {
                for (Dependency dependency : parent.getRequested()) {
                    inherited.add(dependency.getGav());
                }
            }
            for (Dependency dependency : configuration.getRequested()) {
                GroupArtifactVersion gav = dependency.getGav();
                if (!inherited.contains(gav)) {
                    edits.computeIfAbsent(configuration.getName(), key -> new HashMap<>())
                            .computeIfAbsent(gav, key -> new LinkedHashSet<>(Collections.singleton(gav.getVersion())));
                }
            }
        }
    }

    /** Preserve each declaration's request when flattened inherited requests diverge after an edit. */
    static GradleDependencyConfiguration applyRequests(GradleDependencyConfiguration configuration,
            Map<String, Map<GroupArtifactVersion, Set<@Nullable String>>> edits,
            List<MavenRepository> repositories, ExecutionContext ctx) {
        Map<GroupArtifactVersion, Set<@Nullable String>> inherited = new HashMap<>();
        List<GradleDependencyConfiguration> ancestors = new ArrayList<>(configuration.allExtendsFrom());
        ancestors.add(configuration);
        for (GradleDependencyConfiguration ancestor : ancestors) {
            edits.getOrDefault(ancestor.getName(), Collections.emptyMap()).forEach((request, targets) ->
                    inherited.computeIfAbsent(request, key -> new LinkedHashSet<>()).addAll(targets));
        }
        List<Dependency> updated = new ArrayList<>();
        Set<GroupArtifact> changed = new HashSet<>();
        for (Dependency dependency : configuration.getRequested()) {
            GroupArtifactVersion gav = dependency.getGav();
            Set<@Nullable String> targets = inherited.get(gav);
            if (targets == null) {
                updated.add(dependency);
                continue;
            }
            for (String target : targets) {
                updated.add(Objects.equals(target, gav.getVersion()) ? dependency : dependency.withGav(gav.withVersion(target)));
                if (!Objects.equals(target, gav.getVersion())) {
                    changed.add(gav.asGroupArtifact());
                }
            }
        }
        if (changed.isEmpty()) {
            return configuration;
        }
        Set<Dependency> seenRequests = new HashSet<>();
        updated.removeIf(dependency -> changed.contains(dependency.getGav().asGroupArtifact()) && !seenRequests.add(dependency));
        if (updated.equals(configuration.getRequested())) {
            return configuration;
        }
        GradleDependencyConfiguration result = configuration.withRequested(updated).markForReResolution(repositories, ctx);
        Set<GroupArtifact> seen = new HashSet<>();
        Set<GroupArtifact> competing = new HashSet<>();
        for (Dependency dependency : updated) {
            GroupArtifact ga = dependency.getGav().asGroupArtifact();
            if (changed.contains(ga) && !seen.add(ga)) {
                competing.add(ga);
            }
        }
        if (competing.isEmpty()) {
            return result;
        }
        // Published marker APIs resolve each request independently. Select the highest competing
        // resolved component without dropping the lower declaration from the requested model.
        List<ResolvedDependency> selected = new ArrayList<>();
        Map<List<@Nullable String>, Integer> positions = new HashMap<>();
        for (ResolvedDependency dependency : result.getDirectResolved()) {
            if (!competing.contains(dependency.getGav().asGroupArtifact())) {
                selected.add(dependency);
                continue;
            }
            List<@Nullable String> key = Arrays.asList(dependency.getGroupId(), dependency.getArtifactId(),
                    dependency.getType(), dependency.getClassifier());
            Integer position = positions.putIfAbsent(key, selected.size());
            if (position == null) {
                selected.add(dependency);
            } else if (new Version(dependency.getVersion()).compareTo(new Version(selected.get(position).getVersion())) > 0) {
                selected.set(position, dependency);
            }
        }
        return result.withDirectResolved(selected);
    }

}
