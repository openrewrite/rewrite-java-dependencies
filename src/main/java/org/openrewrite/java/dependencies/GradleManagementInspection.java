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

import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.ExecutionContext;
import org.openrewrite.gradle.attributes.Category;
import org.openrewrite.gradle.marker.*;
import org.openrewrite.gradle.trait.ExtraProperty;
import org.openrewrite.gradle.trait.GradleMultiDependency;
import org.openrewrite.gradle.trait.SpringDependencyManagementPluginEntry;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.dependencies.table.DependencyManagementDiagnostics;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaSourceFile;
import org.openrewrite.maven.MavenDownloadingException;
import org.openrewrite.maven.internal.MavenPomDownloader;
import org.openrewrite.maven.tree.*;

import java.util.*;

import static java.util.Collections.emptyList;
import static org.openrewrite.java.dependencies.ManagementInspectionSupport.*;
import static org.openrewrite.java.dependencies.table.DependencyManagementDiagnostics.Reason.*;

/** Current-state inspection using published markers, without updating their resolution state. */
final class GradleManagementInspection {
    private final ManagementInspectionSupport support;
    private final Map<GroupArtifactVersion, Pom> downloaded = new HashMap<>();
    private final Set<String> reported = new HashSet<>();

    GradleManagementInspection(DependencyManagementDiagnostics table, @Nullable String group, @Nullable String artifact) {
        support = new ManagementInspectionSupport(table, group, artifact);
    }

    void inspect(JavaSourceFile source, GradleProject project, ExecutionContext ctx) {
        String path = source.getSourcePath().toString();
        List<Request> requests = new ArrayList<>();
        GradleMultiDependency.matcher().<Integer>asVisitor((multi, unused) -> multi.map(dep -> {
            String group = dep.getDeclaredGroupId();
            String artifact = dep.getDeclaredArtifactId();
            if (group != null && artifact != null && !dep.isPlatform() && support.matches(group, artifact) &&
                literal(dep.getGav().getVersion())) {
                library(dep.getConfigurationName(), dep.getGav(),
                        literal(dep.getDeclaredVersion()) && dep.getVersionVariable() == null ? dep.getDeclaredVersion() : null,
                        project, path, ctx);
            }
            Dependency requested = dep.getResolvedDependency().getRequested();
            if (group != null && artifact != null && !dep.isPlatform() && dep.getVersionVariable() == null &&
                requested.getClassifier() == null && (requested.getType() == null || "jar".equals(requested.getType())) &&
                project.getConfiguration(dep.getConfigurationName()) != null) {
                String version = dep.getDeclaredVersion();
                if (version == null || literal(version)) {
                    requests.add(new Request(dep.getConfigurationName(), new GroupArtifact(group, artifact), version));
                }
            }
            return dep.getTree();
        })).visit(source, 0);

        SpringState spring = springState(source, project, requests, path, ctx);
        // Inspect imports even when no direct request happens to be in scope.
        Map<String, NativeState> nativeStates = new HashMap<>();
        for (GradleDependencyConfiguration configuration : project.getConfigurations()) {
            if (configuration.isCanBeDeclared()) {
                boolean targetRequest = requests.stream().anyMatch(r -> r.configuration.equals(configuration.getName()) && matches(r.ga));
                nativeStates.put(configuration.getName(), nativeState(configuration, project, path, targetRequest, ctx));
            }
        }
        for (Request request : requests) {
            boolean scoped = matches(request.ga);
            NativeState nativeState = nativeStates.get(request.configuration);
            Candidate nativeOwner = nativeState == null ? null : nativeState.versions.get(request.ga);
            Candidate springOwner = spring.versions.get(request.ga);
            if (!scoped && !matches(nativeOwner) && !matches(springOwner)) {
                continue;
            }
            if (nativeState == null || nativeState.unknown.contains(request.ga) || nativeState.incomplete) {
                unknown(request, path, false, ctx);
                continue;
            }
            if (spring.applied) {
                String effective = spring.captured.get(coordinate(request.ga));
                if (!spring.configurationSpecific && (spring.explicit.contains(request.ga) ||
                    spring.complete && springOwner == null && effective == null && request.version != null)) {
                    // Explicit management supersedes imports. A versioned library outside BOM management
                    // is also normal, not evidence of a management problem.
                    continue;
                }
                // The marker has global Spring state, not per-configuration overrides. A mismatch with the
                // resolvable configuration is evidence against attributing the pin to that global state.
                if (!spring.complete || spring.configurationSpecific || springOwner == null ||
                    !Objects.equals(effective, springOwner.version) ||
                    !resolvedCompatible(request, project, effective)) {
                    unknown(request, path, true, ctx);
                    continue;
                }
                if (nativeOwner != null && !nativeOwner.version.equals(springOwner.version)) {
                    unknown(request, path, true, ctx);
                    continue;
                }
                reportPin(request, springOwner, path, ctx);
            } else if (nativeOwner != null) {
                reportPin(request, nativeOwner, path, ctx);
            } else if (request.version == null) {
                // Absence of native constraints is not proof that resolution rules or transitive dependencies
                // cannot supply a version. Keep this unknown rather than assert a broken Gradle build.
                unknown(request, path, false, ctx);
            }
        }
    }

    private NativeState nativeState(GradleDependencyConfiguration configuration, GradleProject project,
                                    String path, boolean targetRequest, ExecutionContext ctx) {
        NativeState state = new NativeState();
        Set<Dependency> dependencies = new LinkedHashSet<>(configuration.getRequested());
        Set<GradleDependencyConstraint> constraints = new LinkedHashSet<>(configuration.getConstraints());
        for (GradleDependencyConfiguration parent : configuration.allExtendsFrom()) {
            dependencies.addAll(parent.getRequested());
            constraints.addAll(parent.getConstraints());
        }
        for (Dependency dependency : dependencies) {
            Category category = dependency.findAttribute(Category.class).orElse(null);
            if (category == null || !category.isBom()) {
                continue;
            }
            GroupArtifactVersion bom = dependency.getGav();
            boolean scoped = targetRequest || support.matches(bom.getGroupId(), bom.getArtifactId());
            ResolvedPom model = resolve(bom, Collections.emptyMap(), project, path, configuration.getName(), scoped, ctx);
            if (model == null) {
                state.incomplete = true;
                continue;
            }
            for (ResolvedManagedDependency managed : model.getDependencyManagement()) {
                if (managed.getClassifier() == null && (managed.getType() == null || "jar".equals(managed.getType()))) {
                    GroupArtifact ga = new GroupArtifact(managed.getGroupId(), managed.getArtifactId());
                    if (literal(managed.getVersion())) {
                        merge(state, ga, new Candidate(managed.getVersion(), bom, category == Category.ENFORCED_PLATFORM ? 3 : 1));
                    } else {
                        state.unknown.add(ga);
                    }
                }
            }
        }
        for (GradleDependencyConstraint constraint : constraints) {
            GroupArtifact ga = new GroupArtifact(constraint.getGroupId(), constraint.getArtifactId());
            String strict = constraint.getStrictVersion();
            String required = constraint.getRequiredVersion();
            String version = nonempty(strict) ? strict : nonempty(required) ? required : constraint.getPreferredVersion();
            if (!literal(version) || !constraint.getRejectedVersions().isEmpty()) {
                state.unknown.add(ga);
            } else {
                merge(state, ga, new Candidate(version, null, nonempty(strict) ? 2 : nonempty(required) ? 1 : 0));
            }
        }
        return state;
    }

    private static void merge(NativeState state, GroupArtifact ga, Candidate next) {
        Candidate previous = state.versions.get(ga);
        if (previous == null) {
            state.versions.put(ga, next);
        } else if (previous.priority == next.priority) {
            if (next.priority >= 2 && !previous.version.equals(next.version)) {
                state.unknown.add(ga); // Conflicting strict or enforced constraints.
            } else if (below(previous.version, next.version)) {
                state.versions.put(ga, next);
            }
        } else if (previous.priority == 2 && next.priority == 1 && below(previous.version, next.version) ||
                   next.priority == 2 && previous.priority == 1 && below(next.version, previous.version)) {
            state.unknown.add(ga); // A minimum above a strict version is not an effective BOM floor.
        } else if (next.priority > previous.priority) {
            state.versions.put(ga, next);
        }
    }

    private SpringState springState(JavaSourceFile source, GradleProject project, List<Request> requests, String path, ExecutionContext ctx) {
        SpringState state = new SpringState();
        SpringDependencyManagementPlugin plugin = project.getSpringDependencyManagementPlugin();
        state.applied = plugin != null || project.getPlugins().stream().anyMatch(p -> "io.spring.dependency-management".equals(p.getId()));
        new JavaIsoVisitor<Integer>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, Integer unused) {
                if ((project.getConfiguration(method.getSimpleName()) != null || "configurations".equals(method.getSimpleName())) &&
                    getCursor().getPathAsStream().anyMatch(v -> v instanceof J.MethodInvocation &&
                            "dependencyManagement".equals(((J.MethodInvocation) v).getSimpleName()))) {
                    state.configurationSpecific = true;
                }
                return super.visitMethodInvocation(method, unused);
            }
        }.visit(source, 0);
        Map<String, String> properties = new HashMap<>();
        new ExtraProperty.Matcher().<Integer>asVisitor((property, unused) -> {
            properties.put(property.getName(), property.getValue());
            return property.getTree();
        }).visit(source, 0);
        List<GroupArtifactVersion> script = new ArrayList<>();
        new SpringDependencyManagementPluginEntry.Matcher().<Integer>asVisitor((entry, unused) -> {
            state.applied = true;
            for (String artifact : entry.getArtifacts()) {
                if ("mavenBom".equals(entry.getTree().getSimpleName())) {
                    String version = entry.getVersionVariable() == null ? entry.getVersion() : properties.get(entry.getVersionVariable());
                    script.add(new GroupArtifactVersion(entry.getGroup(), artifact, version));
                } else {
                    state.explicit.add(new GroupArtifact(entry.getGroup(), artifact));
                }
            }
            return entry.getTree();
        }).visit(source, 0);
        List<GroupArtifactVersion> imports = plugin == null || plugin.getImportedBoms().isEmpty() ? script : plugin.getImportedBoms();
        state.complete = plugin != null && !plugin.getImportedBoms().isEmpty() && !plugin.getManagedVersions().isEmpty();
        if (plugin != null) {
            state.captured.putAll(plugin.getManagedVersions());
        }
        boolean targetRequest = requests.stream().anyMatch(r -> matches(r.ga));
        if (!targetRequest && imports.stream().noneMatch(b -> support.matches(b.getGroupId(), b.getArtifactId()))) {
            return state;
        }
        for (GroupArtifactVersion bom : imports) {
            ResolvedPom model = resolve(bom, properties, project, path, null,
                    targetRequest || support.matches(bom.getGroupId(), bom.getArtifactId()), ctx);
            if (model == null) {
                state.complete = false;
                continue;
            }
            // Spring applies imports in declaration order; later BOMs win. Captured imported properties are
            // only a safe fallback for a single BOM, since they cannot identify per-import overrides.
            if (imports.size() == 1 && plugin != null && !plugin.getImportedProperties().isEmpty()) {
                Map<String, String> captured = new HashMap<>(plugin.getImportedProperties());
                captured.putAll(properties);
                ResolvedPom overridden = resolve(bom, captured, project, path, null, false, ctx);
                if (overridden != null) {
                    model = overridden;
                }
            }
            for (ResolvedManagedDependency managed : model.getDependencyManagement()) {
                if (managed.getVersion() != null && managed.getClassifier() == null &&
                    (managed.getType() == null || "jar".equals(managed.getType()))) {
                    state.versions.put(new GroupArtifact(managed.getGroupId(), managed.getArtifactId()), new Candidate(managed.getVersion(), bom, 1));
                }
            }
        }
        if (state.applied && !state.complete && imports.stream().anyMatch(b -> support.matches(b.getGroupId(), b.getArtifactId()))) {
            support.row(ctx, path, null, SPRING_MANAGEMENT_UNKNOWN, null, null, null, null,
                    "The current tooling model does not capture verifiable Spring BOM management. Rebuild the model and check external or configuration-specific overrides.");
        }
        return state;
    }

    private @Nullable ResolvedPom resolve(GroupArtifactVersion bom, Map<String, String> overrides, GradleProject project,
                                         String path, @Nullable String configuration, boolean scoped, ExecutionContext ctx) {
        if (!literal(bom.getVersion())) {
            if (scoped && reported.add(configuration + ":unknown:" + bom)) {
                support.row(ctx, path, configuration, MANAGEMENT_UNKNOWN, null, null, bom.toString(), null,
                        "The imported BOM version is not a concrete captured version. Its management cannot be verified.");
            }
            return null;
        }
        try {
            MavenPomDownloader downloader = new MavenPomDownloader(ctx);
            Pom pom = download(bom, project, downloader);
            Map<String, String> properties = new HashMap<>(pom.getProperties());
            overrides.forEach((key, value) -> {
                if (properties.containsKey(key)) {
                    properties.put(key, value);
                }
            });
            return pom.withProperties(properties).resolve(emptyList(), downloader, project.getMavenRepositories(), ctx);
        } catch (MavenDownloadingException e) {
            if (scoped && reported.add(configuration + ":failure:" + bom)) {
                support.row(ctx, path, configuration, BOM_UNRESOLVABLE, null, null, bom.toString(), null,
                        "Could not resolve imported BOM POM dependency " + e.getFailedOn() + ". Check the import and repositories.");
            }
            return null;
        }
    }

    private Pom download(GroupArtifactVersion gav, GradleProject project, MavenPomDownloader downloader) throws MavenDownloadingException {
        Pom pom = downloaded.get(gav);
        if (pom == null) {
            pom = downloader.download(gav, null, null, project.getMavenRepositories());
            downloaded.put(gav, pom);
        }
        return pom;
    }

    private void library(String configuration, GroupArtifactVersion gav, @Nullable String declared,
                         GradleProject project, String path, ExecutionContext ctx) {
        try {
            Pom pom = download(gav, project, new MavenPomDownloader(ctx));
            if ("pom".equals(pom.getPackaging()) && !pom.getDependencyManagement().isEmpty()) {
                support.row(ctx, path, configuration, BOM_DECLARED_AS_LIBRARY, coordinate(gav.asGroupArtifact()), declared,
                        gav.toString(), null, "This library declaration refers to a BOM POM. Use platform(...) or enforcedPlatform(...) to import its constraints.");
            }
        } catch (MavenDownloadingException ignored) {
            // A failed library probe is not evidence that the declaration is a BOM.
        }
    }

    private static boolean resolvedCompatible(Request request, GradleProject project, @Nullable String managed) {
        GradleDependencyConfiguration configuration = project.getConfiguration(request.configuration);
        if (configuration == null || managed == null) {
            return false;
        }
        // Only use already captured resolution through published APIs. A direct pin itself may win over
        // Spring management, so either it or the modeled management is compatible with the global marker.
        boolean witnessed = false;
        List<GradleDependencyConfiguration> consumers = new ArrayList<>(project.configurationsExtendingFrom(configuration, true));
        consumers.add(configuration);
        for (GradleDependencyConfiguration consumer : consumers) {
            if (!consumer.isCanBeResolved()) {
                continue;
            }
            for (ResolvedDependency resolved : consumer.getDirectResolved()) {
                if (request.ga.getGroupId().equals(resolved.getGroupId()) && request.ga.getArtifactId().equals(resolved.getArtifactId())) {
                    witnessed = true;
                    if (!managed.equals(resolved.getVersion()) && !Objects.equals(request.version, resolved.getVersion())) {
                        return false;
                    }
                }
            }
        }
        return witnessed;
    }

    private void reportPin(Request request, Candidate owner, String path, ExecutionContext ctx) {
        if (owner.bom != null && below(request.version, owner.version)) {
            support.row(ctx, path, request.configuration, PIN_BELOW_BOM, coordinate(request.ga), request.version,
                    owner.bom.toString(), owner.version,
                    "The direct literal request is below current BOM management. The requested version is not necessarily the resolved version, including under an enforced platform.");
        }
    }

    private void unknown(Request request, String path, boolean spring, ExecutionContext ctx) {
        support.row(ctx, path, request.configuration, spring ? SPRING_MANAGEMENT_UNKNOWN : MANAGEMENT_UNKNOWN,
                coordinate(request.ga), request.version, null, null,
                "Could not verify effective " + (spring ? "Spring " : "") + "management for this declaration. Check external rules and configuration-specific management.");
    }

    private boolean matches(GroupArtifact ga) {
        return support.matches(ga.getGroupId(), ga.getArtifactId());
    }

    private boolean matches(@Nullable Candidate candidate) {
        return candidate != null && candidate.bom != null && support.matches(candidate.bom.getGroupId(), candidate.bom.getArtifactId());
    }

    private static boolean nonempty(@Nullable String value) {
        return value != null && !value.isEmpty();
    }

    private static String coordinate(GroupArtifact ga) {
        return ga.getGroupId() + ":" + ga.getArtifactId();
    }

    private static class NativeState {
        final Map<GroupArtifact, Candidate> versions = new HashMap<>();
        final Set<GroupArtifact> unknown = new HashSet<>();
        boolean incomplete;
    }

    private static class SpringState {
        final Map<GroupArtifact, Candidate> versions = new LinkedHashMap<>();
        final Map<String, String> captured = new HashMap<>();
        final Set<GroupArtifact> explicit = new HashSet<>();
        boolean applied;
        boolean complete;
        boolean configurationSpecific;
    }

    @Value
    private static class Candidate {
        String version;
        @Nullable
        GroupArtifactVersion bom;
        int priority;
    }

    @Value
    private static class Request {
        String configuration;
        GroupArtifact ga;
        @Nullable
        String version;
    }
}
