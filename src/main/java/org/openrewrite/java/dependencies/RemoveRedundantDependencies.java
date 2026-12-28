/*
 * Copyright 2025 the original author or authors.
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

import lombok.EqualsAndHashCode;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.gradle.marker.GradleDependencyConfiguration;
import org.openrewrite.gradle.marker.GradleProject;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.internal.StringUtils;
import org.openrewrite.maven.MavenDownloadingException;
import org.openrewrite.maven.MavenDownloadingExceptions;
import org.openrewrite.maven.MavenExecutionContextView;
import org.openrewrite.maven.internal.MavenPomDownloader;
import org.openrewrite.maven.tree.*;

import java.util.*;

import static java.util.Collections.*;

@EqualsAndHashCode(callSuper = false)
@Value
public class RemoveRedundantDependencies extends ScanningRecipe<RemoveRedundantDependencies.Accumulator> {

    @Option(displayName = "Group ID",
            description = "The first part of a dependency coordinate `com.google.guava:guava:VERSION` of the parent dependency. This can be a glob expression.",
            example = "com.fasterxml.jackson.core")
    String groupId;

    @Option(displayName = "Artifact ID",
            description = "The second part of a dependency coordinate `com.google.guava:guava:VERSION` of the parent dependency. This can be a glob expression.",
            example = "jackson-databind")
    String artifactId;

    String displayName = "Remove redundant explicit dependencies";

    @Override
    public String getInstanceNameSuffix() {
        // Null when rendering the descriptor of an unconfigured recipe
        if (groupId == null || artifactId == null) {
            return "";
        }
        return String.format("`%s:%s`", groupId, artifactId);
    }

    String description = "Remove explicit dependencies that are already provided transitively by a specified dependency. " +
                "This recipe downloads and resolves the parent dependency's POM to determine its true transitive " +
                "dependencies, allowing it to detect redundancies even when both dependencies are explicitly declared. " +
                "A direct dependency is only removed when the transitive one provides it at the exact same scope and " +
                "with the same declared exclusions, so that removing it does not change the effective classpath. " +
                "Declarations that constrain resolution through a version range or dynamic version, such as a Gradle " +
                "`version { strictly ... }` block, are never removed, and neither are declarations with a classifier " +
                "or a type other than `jar`.";

    @Value
    public static class Accumulator {
        Map<String, Map<String, Set<TransitiveDependency>>> transitivesByProjectAndScope;
        // Maven only: everything each direct dependency brings in, to spot versions mediation could downgrade to
        Map<String, Set<TransitiveDependency>> directClosuresByProject;
    }

    @Value
    public static class TransitiveDependency {
        ResolvedGroupArtifactVersion gav;
        Set<GroupArtifact> exclusions;
        // The direct dependency whose closure supplied this entry, so that a dependency is never
        // considered redundant on the strength of its own transitives. Without this a glob such as
        // `*` would match every declaration and, in the absence of any other guard, delete them all.
        GroupArtifact providedBy;
        // Every path from the provider passes through a runtime dependency, so it is not on the compile classpath
        boolean runtimeOnly;
    }

    @Override
    public Accumulator getInitialValue(ExecutionContext ctx) {
        return new Accumulator(new HashMap<>(), new HashMap<>());
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Accumulator acc) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree == null) {
                    return null;
                }

                tree.getMarkers().findFirst(GradleProject.class).ifPresent(gradle -> {
                    String projectId = gradle.getGroup() + ":" + gradle.getName();
                    MavenPomDownloader downloader = new MavenPomDownloader(ctx);

                    for (GradleDependencyConfiguration conf : gradle.getConfigurations()) {
                        for (ResolvedDependency dep : conf.getResolved()) {
                            if (dep.isDirect() &&
                                    StringUtils.matchesGlob(dep.getGroupId(), groupId) &&
                                    StringUtils.matchesGlob(dep.getArtifactId(), artifactId)) {
                                Set<TransitiveDependency> transitives = acc.transitivesByProjectAndScope
                                        .computeIfAbsent(projectId, k -> new HashMap<>())
                                        .computeIfAbsent(conf.getName(), k -> new HashSet<>());
                                resolveTransitivesFromPom(
                                        dep.getGav(),
                                        dep.getEffectiveExclusions(),
                                        gradle.getMavenRepositories(),
                                        downloader,
                                        ctx,
                                        transitives);
                            }
                        }
                    }
                });

                tree.getMarkers().findFirst(MavenResolutionResult.class).map(currentMrr -> MavenExecutionContextView.view(ctx).getResolutionResult(currentMrr)).ifPresent(maven -> {
                    String projectId = maven.getPom().getGroupId() + ":" + maven.getPom().getArtifactId();
                    MavenPomDownloader downloader = new MavenPomDownloader(ctx);

                    // A direct dependency appears under every scope bucket it is visible in, so process
                    // each matching parent once, keyed by its own effective (declared) scope.
                    Set<String> processed = new HashSet<>();
                    for (List<ResolvedDependency> deps : maven.getDependencies().values()) {
                        for (ResolvedDependency dep : deps) {
                            // An optional provider is not passed on to consumers, while the declaration it would replace is
                            if (dep.isDirect() &&
                                    !"true".equals(dep.getRequested().getOptional()) &&
                                    StringUtils.matchesGlob(dep.getGroupId(), groupId) &&
                                    StringUtils.matchesGlob(dep.getArtifactId(), artifactId) &&
                                    processed.add(dep.getGroupId() + ":" + dep.getArtifactId())) {
                                Scope depScope = Scope.fromName(dep.getRequested().getScope());
                                Set<TransitiveDependency> transitives = acc.transitivesByProjectAndScope
                                        .computeIfAbsent(projectId, k -> new HashMap<>())
                                        .computeIfAbsent(depScope.name().toLowerCase(), k -> new HashSet<>());
                                resolveTransitivesFromPom(
                                        dep.getGav(),
                                        exclusionsOf(dep),
                                        maven.getPom().getRepositories(),
                                        downloader,
                                        ctx,
                                        transitives);
                            }
                        }
                    }

                    if (!processed.isEmpty() && hasUnmanagedCandidate(maven,
                            acc.transitivesByProjectAndScope.getOrDefault(projectId, emptyMap()))) {
                        Set<TransitiveDependency> closures = acc.directClosuresByProject
                                .computeIfAbsent(projectId, k -> new HashSet<>());
                        Set<String> visitedDirects = new HashSet<>();
                        for (List<ResolvedDependency> deps : maven.getDependencies().values()) {
                            for (ResolvedDependency dep : deps) {
                                if (dep.isDirect() && visitedDirects.add(dep.getGroupId() + ":" + dep.getArtifactId())) {
                                    resolveTransitivesFromPom(
                                            dep.getGav(),
                                            exclusionsOf(dep),
                                            maven.getPom().getRepositories(),
                                            downloader,
                                            ctx,
                                            closures);
                                }
                            }
                        }
                    }
                });

                return tree;
            }

            private void resolveTransitivesFromPom(
                    ResolvedGroupArtifactVersion gav,
                    List<GroupArtifact> effectiveExclusions,
                    List<MavenRepository> repositories,
                    MavenPomDownloader downloader,
                    ExecutionContext ctx,
                    Set<TransitiveDependency> transitives) {
                List<MavenRepository> repos = withMavenCentral(repositories);
                GroupArtifact providedBy = new GroupArtifact(gav.getGroupId(), gav.getArtifactId());
                try {
                    Pom pom = downloader.download(gav.asGroupArtifactVersion(), null, null, repos);
                    ResolvedPom resolvedPom = pom.resolve(emptyList(), downloader, repos, ctx);
                    ResolvedPom patchedPom = applyExclusions(resolvedPom, effectiveExclusions);

                    Set<String> visited = new HashSet<>();
                    for (ResolvedDependency dep : patchedPom.resolveDependencies(Scope.Compile, downloader, ctx)) {
                        // The provider is resolved as the root, so its own optional dependencies are listed here,
                        // even though a project depending on the provider never receives them
                        if (!Boolean.TRUE.equals(dep.getOptional())) {
                            collectAllDependencies(dep, transitives, visited, providedBy, false);
                        }
                    }
                } catch (MavenDownloadingException | MavenDownloadingExceptions e) {
                    // If we can't download/resolve the POM, fall back to not detecting redundancies
                    // This is a best-effort approach
                }
            }

            private ResolvedPom applyExclusions(ResolvedPom resolvedPom, List<GroupArtifact> effectiveExclusions) {
                ResolvedPom patchedPom = resolvedPom.withRequested(resolvedPom.getRequested().withDependencies(
                        ListUtils.filter(resolvedPom.getRequested().getDependencies(), d -> effectiveExclusions.stream()
                                .noneMatch(e -> e.getGroupId().equals(d.getGroupId()) && e.getArtifactId().equals(d.getArtifactId())))));
                patchedPom.getRequestedDependencies().removeIf(d -> effectiveExclusions.stream()
                        .anyMatch(e -> e.getGroupId().equals(d.getGroupId()) && e.getArtifactId().equals(d.getArtifactId())));
                return patchedPom;
            }

            private void collectAllDependencies(ResolvedDependency dep, Set<TransitiveDependency> transitives,
                                                Set<String> visited, GroupArtifact providedBy, boolean viaRuntime) {
                boolean runtimeOnly = viaRuntime || "runtime".equals(dep.getRequested().getScope());
                // Tracked per path kind, so that a compile path to an entry already reached at runtime is still seen
                if (visited.add(dep.getGav() + (runtimeOnly ? "/runtime" : "/compile"))) {
                    if (isPlainJar(dep.getRequested())) {
                        transitives.add(new TransitiveDependency(dep.getGav(), declaredExclusions(dep), providedBy, runtimeOnly));
                    }
                    for (ResolvedDependency transitive : dep.getDependencies()) {
                        collectAllDependencies(transitive, transitives, visited, providedBy, runtimeOnly);
                    }
                }
            }
        };
    }

    // The effective exclusions can come back empty for an exclusion the build declares, when the excluded artifact is
    // also reached some other way, so a declared exclusion of the provider is added back. Without it a provider that
    // excludes an artifact would be credited with supplying it, and the explicit declaration that is the only
    // supplier would be removed.
    private static List<GroupArtifact> exclusionsOf(ResolvedDependency dep) {
        List<GroupArtifact> declared = dep.getRequested().getExclusions();
        if (declared == null || declared.isEmpty()) {
            return dep.getEffectiveExclusions();
        }
        List<GroupArtifact> exclusions = new ArrayList<>(dep.getEffectiveExclusions());
        for (GroupArtifact exclusion : declared) {
            if (!exclusions.contains(exclusion)) {
                exclusions.add(exclusion);
            }
        }
        return exclusions;
    }

    // Sibling closures are only needed to protect a declaration the provider supplies at the same version and that
    // dependencyManagement leaves to mediation. Resolving them costs a POM download per direct dependency, so they
    // are skipped when no such declaration exists.
    private static boolean hasUnmanagedCandidate(MavenResolutionResult maven, Map<String, Set<TransitiveDependency>> suppliedByScope) {
        for (List<ResolvedDependency> deps : maven.getDependencies().values()) {
            for (ResolvedDependency dep : deps) {
                if (dep.isDirect() && maven.getPom().getManagedVersion(dep.getGroupId(), dep.getArtifactId(), null, null) == null) {
                    for (Set<TransitiveDependency> supplied : suppliedByScope.values()) {
                        for (TransitiveDependency t : supplied) {
                            if (t.getGav().getGroupId().equals(dep.getGroupId()) &&
                                    t.getGav().getArtifactId().equals(dep.getArtifactId()) &&
                                    t.getGav().getVersion().equals(dep.getVersion())) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }

    // Declared (requested) exclusions rather than effective ones: within a large tree the effective set is
    // corrupted by dependency mediation, as an artifact excluded here may already have been pruned by a shared
    // node elsewhere, in which case the exclusion never fires and drops out of getEffectiveExclusions().
    private static Set<GroupArtifact> declaredExclusions(ResolvedDependency dep) {
        List<GroupArtifact> exclusions = dep.getRequested().getExclusions();
        return exclusions == null || exclusions.isEmpty() ? emptySet() : new HashSet<>(exclusions);
    }

    private static boolean isPlainJar(Dependency dependency) {
        return StringUtils.isBlank(dependency.getClassifier()) &&
                (dependency.getType() == null || "jar".equals(dependency.getType()));
    }

    // A classifier or type variant, such as `sources` or a `test-jar`, is never what a provider supplies. Because
    // RemoveDependency matches on group and artifact only, a plain jar declared next to such a variant is kept too
    private static Set<GroupArtifact> declaredAsVariant(Collection<Dependency> requested) {
        Set<GroupArtifact> variants = new HashSet<>();
        for (Dependency dependency : requested) {
            if (!isPlainJar(dependency)) {
                variants.add(new GroupArtifact(dependency.getGroupId(), dependency.getArtifactId()));
            }
        }
        return variants;
    }

    private static boolean constrainsResolution(ResolvedDependency dep) {
        return isDynamic(dep.getRequested().getVersion());
    }

    private static boolean isDynamic(@Nullable String version) {
        return version != null &&
                (version.startsWith("[") || version.startsWith("(") || version.startsWith("]") ||
                        version.endsWith("+") || version.startsWith("latest."));
    }

    private static List<MavenRepository> withMavenCentral(List<MavenRepository> repositories) {
        List<MavenRepository> effectiveRepos = new ArrayList<>(repositories);
        if (effectiveRepos.stream().noneMatch(r -> r.getUri().contains("repo.maven.apache.org") ||
                r.getUri().contains("repo1.maven.org"))) {
            effectiveRepos.add(MavenRepository.MAVEN_CENTRAL);
        }
        return effectiveRepos;
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Accumulator acc) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (!(tree instanceof SourceFile)) {
                    return tree;
                }

                Optional<GradleProject> gradleOpt = tree.getMarkers().findFirst(GradleProject.class);
                if (gradleOpt.isPresent()) {
                    GradleProject gradle = gradleOpt.get();
                    return handleGradle(ctx, gradle, tree);
                }

                Optional<MavenResolutionResult> mavenOpt = tree.getMarkers().findFirst(MavenResolutionResult.class).map(currentMrr -> MavenExecutionContextView.view(ctx).getResolutionResult(currentMrr));
                if (mavenOpt.isPresent()) {
                    MavenResolutionResult maven = mavenOpt.get();
                    return handleMaven(ctx, maven, tree);
                }

                return tree;
            }

            private @Nullable Tree handleGradle(ExecutionContext ctx, GradleProject gradle, Tree result) {
                String projectId = gradle.getGroup() + ":" + gradle.getName();
                Map<String, Set<TransitiveDependency>> scopeToTransitives =
                        acc.transitivesByProjectAndScope.getOrDefault(projectId, emptyMap());
                List<Dependency> requested = new ArrayList<>();
                for (GradleDependencyConfiguration conf : gradle.getConfigurations()) {
                    requested.addAll(conf.getRequested());
                }
                Set<GroupArtifact> keep = declaredAsVariant(requested);
                // In an LST from before rewrite 8.129 a resolved dependency can lack the dynamic version it was declared with
                for (Dependency dependency : requested) {
                    if (isDynamic(dependency.getVersion())) {
                        keep.add(new GroupArtifact(dependency.getGroupId(), dependency.getArtifactId()));
                    }
                }

                // Decide from the trees Gradle itself resolved, which already reflect exclusions, variants and
                // runtime-only dependencies. RemoveDependency drops the declaration from every configuration, so it
                // has to be redundant on every classpath it is a direct dependency of.
                Set<TransitiveDependency> pomTransitives = new HashSet<>();
                scopeToTransitives.values().forEach(pomTransitives::addAll);
                Map<GroupArtifact, Boolean> redundantEverywhere = new LinkedHashMap<>();
                for (GradleDependencyConfiguration conf : gradle.getConfigurations()) {
                    if (!conf.isCanBeResolved()) {
                        continue;
                    }
                    List<ResolvedDependency> directs = conf.getDirectResolved();
                    List<ResolvedDependency> providers = new ArrayList<>();
                    for (ResolvedDependency d : directs) {
                        if (isProvider(d)) {
                            providers.add(d);
                        }
                    }
                    for (ResolvedDependency dep : directs) {
                        GroupArtifact ga = new GroupArtifact(dep.getGroupId(), dep.getArtifactId());
                        boolean redundant = isRedundantInGradle(dep, providers, keep, pomTransitives);
                        redundantEverywhere.merge(ga, redundant, Boolean::logicalAnd);
                    }
                }

                // What a project exports to its consumers, such as through `api`, is never resolved here. A provider
                // that is not exported alongside it does not stand in for it, so consumers would lose it.
                for (GradleDependencyConfiguration conf : gradle.getConfigurations()) {
                    if (conf.isCanBeResolved() || !conf.isCanBeConsumed()) {
                        continue;
                    }
                    Map<GroupArtifact, Set<@Nullable String>> exported = new HashMap<>();
                    addDeclaredVersions(conf, exported);
                    for (GradleDependencyConfiguration extended : conf.allExtendsFrom()) {
                        addDeclaredVersions(extended, exported);
                    }
                    boolean runtimeView = isRuntimeView(conf);
                    for (GroupArtifact ga : exported.keySet()) {
                        redundantEverywhere.computeIfPresent(ga, (k, redundant) ->
                                redundant && isExportedByAnotherProvider(ga, exported, runtimeView, gradle, keep, pomTransitives));
                    }
                }

                for (Map.Entry<GroupArtifact, Boolean> e : redundantEverywhere.entrySet()) {
                    if (e.getValue()) {
                        // Only from the configurations that declare it, so the buildscript classpath is left alone
                        for (GradleDependencyConfiguration conf : gradle.getConfigurations()) {
                            if (conf.findRequestedDependency(e.getKey().getGroupId(), e.getKey().getArtifactId()) != null) {
                                result = new RemoveDependency(
                                        e.getKey().getGroupId(), e.getKey().getArtifactId(), null, conf.getName(), null)
                                        .getVisitor().visit(result, ctx);
                            }
                        }
                    }
                }
                return result;
            }

            private void addDeclaredVersions(GradleDependencyConfiguration conf, Map<GroupArtifact, Set<@Nullable String>> versions) {
                for (Dependency dependency : conf.getRequested()) {
                    if (dependency.getGroupId() != null) {
                        versions.computeIfAbsent(new GroupArtifact(dependency.getGroupId(), dependency.getArtifactId()), k -> new HashSet<>())
                                .add(dependency.getVersion());
                    }
                }
            }

            private boolean isRuntimeView(GradleDependencyConfiguration conf) {
                String usage = conf.getAttributes().get("org.gradle.usage");
                if (usage != null) {
                    return usage.contains("runtime");
                }
                // Such as the legacy `default` configuration, which carries the runtime classpath
                String name = conf.getName().toLowerCase();
                return !name.contains("api") && !name.contains("compile");
            }

            // Judged on the classpath a consumer of that export resolves, compile for `api` and runtime for `implementation`.
            // Versions come from the exported declarations, as one that is not exported can raise what is resolved here
            private boolean isExportedByAnotherProvider(GroupArtifact ga, Map<GroupArtifact, Set<@Nullable String>> exported, boolean runtimeView,
                                                        GradleProject gradle, Set<GroupArtifact> keep,
                                                        Set<TransitiveDependency> pomTransitives) {
                for (GradleDependencyConfiguration conf : gradle.getConfigurations()) {
                    if (!conf.isCanBeResolved() || isRuntimeView(conf) != runtimeView) {
                        continue;
                    }
                    ResolvedDependency declared = null;
                    List<ResolvedDependency> exportedProviders = new ArrayList<>();
                    for (ResolvedDependency direct : conf.getDirectResolved()) {
                        GroupArtifact directGa = new GroupArtifact(direct.getGroupId(), direct.getArtifactId());
                        if (directGa.equals(ga)) {
                            declared = direct;
                        } else if (isProvider(direct) && resolvesAsDeclared(direct, exported.getOrDefault(directGa, emptySet()))) {
                            exportedProviders.add(direct);
                        }
                    }
                    if (declared != null &&
                            isRedundantInGradle(declared, exportedProviders, keep, pomTransitives) &&
                            requestDeclaredVersions(exportedProviders, declared, exported.get(ga), pomTransitives)) {
                        return true;
                    }
                }
                return false;
            }

            private boolean requestDeclaredVersions(List<ResolvedDependency> providers, ResolvedDependency dep,
                                                    Set<@Nullable String> declaredVersions, Set<TransitiveDependency> pomTransitives) {
                return declaredVersions.stream().allMatch(declared -> declared == null ||
                        providers.stream().anyMatch(provider -> requestsAtLeast(declared, dep, provider, pomTransitives)));
            }

            private boolean resolvesAsDeclared(ResolvedDependency provider, Set<@Nullable String> declaredVersions) {
                return declaredVersions.stream().anyMatch(declared -> declared == null ||
                        declared.equals(provider.getVersion()) || isDynamic(declared));
            }

            private boolean isProvider(ResolvedDependency dep) {
                return StringUtils.matchesGlob(dep.getGroupId(), groupId) &&
                        StringUtils.matchesGlob(dep.getArtifactId(), artifactId);
            }

            private boolean isRedundantInGradle(ResolvedDependency dep, List<ResolvedDependency> providers,
                                                Set<GroupArtifact> keep, Set<TransitiveDependency> pomTransitives) {
                // The declaration's own exclusions don't matter: Gradle only excludes a module when every path to it
                // does, so while the provider also brings this dependency, those exclusions already have no effect
                if (constrainsResolution(dep) ||
                        keep.contains(new GroupArtifact(dep.getGroupId(), dep.getArtifactId()))) {
                    return false;
                }
                for (ResolvedDependency provider : providers) {
                    if (provider.getGroupId().equals(dep.getGroupId()) && provider.getArtifactId().equals(dep.getArtifactId())) {
                        continue;
                    }
                    if (inTree(provider, dep.getGroupId(), dep.getArtifactId(), new HashSet<>()) &&
                            !wouldLowerVersion(dep, provider, pomTransitives)) {
                        return true;
                    }
                }
                return false;
            }

            private boolean inTree(ResolvedDependency node, String g, String a, Set<ResolvedDependency> seen) {
                for (ResolvedDependency child : node.getDependencies()) {
                    if (child.getGroupId().equals(g) && child.getArtifactId().equals(a)) {
                        return true;
                    }
                    if (seen.add(child) && inTree(child, g, a, seen)) {
                        return true;
                    }
                }
                return false;
            }

            // Gradle picks the highest requested version. The resolved tree shows only the winner, so the provider's
            // own request comes from its POM: removal is safe when the declaration is versionless (a platform or
            // constraint still governs), when something else already selected a higher version, or when the
            // provider asks for at least the declared version.
            private boolean wouldLowerVersion(ResolvedDependency dep, ResolvedDependency provider, Set<TransitiveDependency> pomTransitives) {
                String declared = dep.getRequested().getVersion();
                return declared != null && declared.equals(dep.getVersion()) &&
                        !requestsAtLeast(declared, dep, provider, pomTransitives);
            }

            private boolean requestsAtLeast(String version, ResolvedDependency dep, ResolvedDependency provider,
                                            Set<TransitiveDependency> pomTransitives) {
                Version minimum = new Version(version);
                for (TransitiveDependency t : pomTransitives) {
                    if (t.getProvidedBy().getGroupId().equals(provider.getGroupId()) &&
                            t.getProvidedBy().getArtifactId().equals(provider.getArtifactId()) &&
                            t.getGav().getGroupId().equals(dep.getGroupId()) &&
                            t.getGav().getArtifactId().equals(dep.getArtifactId()) &&
                            new Version(t.getGav().getVersion()).compareTo(minimum) >= 0) {
                        return true;
                    }
                }
                return false;
            }

            private @Nullable Tree handleMaven(ExecutionContext ctx, MavenResolutionResult maven, Tree result) {
                String projectId = maven.getPom().getGroupId() + ":" + maven.getPom().getArtifactId();
                Map<String, Set<TransitiveDependency>> scopeToTransitives =
                        acc.transitivesByProjectAndScope.getOrDefault(projectId, emptyMap());
                Set<GroupArtifact> variants = declaredAsVariant(maven.getPom().getRequestedDependencies());
                Set<TransitiveDependency> directClosures =
                        acc.directClosuresByProject.getOrDefault(projectId, emptySet());

                // A direct dependency appears under every scope bucket it is visible in; evaluate each
                // one once using its own effective scope so a wider transitive scope does not falsely
                // mark a narrower direct declaration as redundant.
                Set<String> processed = new HashSet<>();
                for (List<ResolvedDependency> deps : maven.getDependencies().values()) {
                    for (ResolvedDependency dep : deps) {
                        if (dep.isDirect() &&
                                processed.add(dep.getGroupId() + ":" + dep.getArtifactId())) {
                            Scope depScope = Scope.fromName(dep.getRequested().getScope());
                            Set<TransitiveDependency> transitives = scopeToTransitives.getOrDefault(
                                    depScope.name().toLowerCase(), emptySet());
                            boolean needsCompileClasspath = depScope == Scope.Compile || depScope == Scope.Provided;
                            if (isRedundant(dep, transitives, variants, needsCompileClasspath) &&
                                    !isDowngradedByRemoval(maven.getPom(), dep, directClosures)) {
                                result = new RemoveDependency(
                                        dep.getGroupId(), dep.getArtifactId(), null, null, depScope.name().toLowerCase())
                                        .getVisitor().visit(result, ctx);
                            }
                        }
                    }
                }
                return result;
            }

            private boolean isRedundant(ResolvedDependency dep, Set<TransitiveDependency> transitives,
                                        Set<GroupArtifact> variants, boolean needsCompileClasspath) {
                if (constrainsResolution(dep) ||
                        variants.contains(new GroupArtifact(dep.getGroupId(), dep.getArtifactId()))) {
                    return false;
                }
                Set<GroupArtifact> depExclusions = declaredExclusions(dep);
                for (TransitiveDependency transitive : transitives) {
                    ResolvedGroupArtifactVersion gav = transitive.getGav();
                    if (dep.getGroupId().equals(gav.getGroupId()) &&
                            dep.getArtifactId().equals(gav.getArtifactId()) &&
                            dep.getVersion().equals(gav.getVersion()) &&
                            depExclusions.equals(transitive.getExclusions()) &&
                            !(needsCompileClasspath && transitive.isRuntimeOnly()) &&
                            !isProvidedByItself(dep, transitive)) {
                        return true;
                    }
                }
                return false;
            }

            // A managed version applies to transitive dependencies too, so once the declaration is gone it decides the
            // version instead of mediation. Ending up on a newer version is fine
            private boolean isDowngradedByRemoval(ResolvedPom pom, ResolvedDependency dep, Set<TransitiveDependency> directClosures) {
                String managed = pom.getManagedVersion(dep.getGroupId(), dep.getArtifactId(), null, null);
                if (managed != null) {
                    return new Version(managed).compareTo(new Version(dep.getVersion())) < 0;
                }
                return isMediatedToALowerVersion(dep, directClosures);
            }

            // Maven picks by depth and declaration order, so dropping the declaration could downgrade to this older
            // version
            private boolean isMediatedToALowerVersion(ResolvedDependency dep, Set<TransitiveDependency> directClosures) {
                Version declared = new Version(dep.getVersion());
                for (TransitiveDependency other : directClosures) {
                    ResolvedGroupArtifactVersion gav = other.getGav();
                    if (dep.getGroupId().equals(gav.getGroupId()) &&
                            dep.getArtifactId().equals(gav.getArtifactId()) &&
                            new Version(gav.getVersion()).compareTo(declared) < 0 &&
                            !isProvidedByItself(dep, other)) {
                        return true;
                    }
                }
                return false;
            }

            private boolean isProvidedByItself(ResolvedDependency dep, TransitiveDependency transitive) {
                GroupArtifact providedBy = transitive.getProvidedBy();
                return dep.getGroupId().equals(providedBy.getGroupId()) &&
                        dep.getArtifactId().equals(providedBy.getArtifactId());
            }
        };
    }
}
