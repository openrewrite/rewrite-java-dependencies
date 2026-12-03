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

import lombok.EqualsAndHashCode;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.gradle.marker.GradleDependencyConfiguration;
import org.openrewrite.gradle.marker.GradleProject;
import org.openrewrite.gradle.trait.GradleDependency;
import org.openrewrite.gradle.trait.GradleMultiDependency;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.marker.JavaSourceSet;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaSourceFile;
import org.openrewrite.maven.MavenDownloadingException;
import org.openrewrite.maven.MavenIsoVisitor;
import org.openrewrite.maven.tree.*;
import org.openrewrite.semver.DependencyMatcher;
import org.openrewrite.xml.ChangeTagValueVisitor;
import org.openrewrite.xml.tree.Xml;

import java.util.*;

/** Raises existing literal dependency pins without changing their BOM or their version owner. */
@Value
@EqualsAndHashCode(callSuper = false)
public class RaiseDependencyVersionsToBom extends ScanningRecipe<Set<GroupArtifact>> {
    @Option(displayName = "Group ID", description = "The group ID of direct dependencies to align. Accepts glob expressions.",
            example = "org.junit.*")
    String groupId;

    @Option(displayName = "Artifact ID", description = "The artifact ID of direct dependencies to align. Accepts glob expressions.",
            example = "*")
    String artifactId;

    @Override
    public String getDisplayName() {
        return "Raise dependency versions to their BOM floor";
    }

    @Override
    public String getDescription() {
        return "Raise targeted direct Maven and Gradle dependencies with concrete literal version pins to their " +
                "effective, verifiable BOM version. Higher pins remain unchanged. Versionless declarations, properties, " +
                "variables, catalogs, rich versions and ambiguous management are skipped. BOMs and version declarations " +
                "are never added or removed. Gradle supports native platforms and Spring dependency management imports " +
                "when the captured managed version is independently corroborated by the imported BOMs.";
    }

    @Override
    public Set<GroupArtifact> getInitialValue(ExecutionContext ctx) {
        return new HashSet<>();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Set<GroupArtifact> projects) {
        return new MavenIsoVisitor<ExecutionContext>() {
            @Override
            public Xml.Document visitDocument(Xml.Document document, ExecutionContext ctx) {
                ResolvedPom pom = getResolutionResult().getPom();
                projects.add(new GroupArtifact(pom.getGroupId(), pom.getArtifactId()));
                return document;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Set<GroupArtifact> projects) {
        MavenIsoVisitor<ExecutionContext> maven = new MavenIsoVisitor<ExecutionContext>() {
            @Override
            public Xml.Tag visitTag(Xml.Tag tag, ExecutionContext ctx) {
                Xml.Tag t = super.visitTag(tag, ctx);
                if (!isDependencyTag(groupId, artifactId)) {
                    return t;
                }
                String current = t.getChildValue("version").orElse(null);
                ResolvedDependency dependency = findDependency(t);
                if (!BomPinAlignment.isConcreteVersion(current) || dependency == null ||
                        projects.contains(dependency.getGav().asGroupArtifact()) || "pom".equals(dependency.getType())) {
                    return t;
                }
                // Use effective management (including parent imports), not the first BOM in the source.
                ResolvedManagedDependency managed = getResolutionResult().getPom().getManagedDependency(
                        dependency.getGroupId(), dependency.getArtifactId(), dependency.getType(), dependency.getClassifier());
                String floor = managed == null || managed.getBomGav() == null ? null : managed.getVersion();
                if (!BomPinAlignment.isConcreteVersion(floor) || new Version(floor).compareTo(new Version(current)) <= 0) {
                    return t;
                }
                maybeUpdateModel();
                return (Xml.Tag) new ChangeTagValueVisitor<ExecutionContext>(t.getChild("version").get(), floor)
                        .visitNonNull(t, ctx, getCursor().getParentOrThrow());
            }
        };
        JavaIsoVisitor<ExecutionContext> gradle = new JavaIsoVisitor<ExecutionContext>() {
            @Nullable GradleProject project;
            final Map<String, Map<GroupArtifactVersion, Set<@Nullable String>>> requests = new HashMap<>();
            final Set<String> opaqueConfigurations = new HashSet<>();

            @Override
            public boolean isAcceptable(SourceFile sourceFile, ExecutionContext ctx) {
                String path = sourceFile.getSourcePath().toString();
                return sourceFile instanceof JavaSourceFile && (path.endsWith(".gradle") || path.endsWith(".gradle.kts"));
            }

            @Override
            public @Nullable J visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (!(tree instanceof JavaSourceFile)) {
                    return super.visit(tree, ctx);
                }
                JavaSourceFile original = (JavaSourceFile) tree;
                project = original.getMarkers().findFirst(GradleProject.class).orElse(null);
                requests.clear();
                opaqueConfigurations.clear();
                if (project == null) {
                    return (J) original;
                }
                // An opaque declaration may share a flattened request with a literal in this configuration.
                // Without its coordinates, changing either request would invent declaration ownership.
                new JavaIsoVisitor<ExecutionContext>() {
                    @Override
                    public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext context) {
                        GradleMultiDependency dependencies = GradleMultiDependency.matcher().get(getCursor()).orElse(null);
                        if (dependencies != null) {
                            int[] recognized = {0};
                            dependencies.forEach(dependency -> recognized[0]++);
                            int expected = dependencies.isVarargs() ? method.getArguments().size() : 1;
                            if (recognized[0] < expected) {
                                opaqueConfigurations.add(method.getSimpleName());
                            }
                        }
                        return super.visitMethodInvocation(method, context);
                    }
                }.visit(original, ctx);
                JavaSourceFile result = (JavaSourceFile) super.visit(tree, ctx);
                if (result != original) {
                    BomPinAlignment.retainUneditedRequests(project, requests);
                    GradleProject updated = project.mapConfigurations(conf ->
                            BomPinAlignment.applyRequests(conf, requests, project.getMavenRepositories(), ctx), ctx);
                    result = result.withMarkers(result.getMarkers().setByType(updated));
                    JavaSourceSet.markDirty(ctx, project.getProjectName());
                }
                return (J) result;
            }

            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation m = super.visitMethodInvocation(method, ctx);
                if (project == null || ambiguousScope()) {
                    return m;
                }
                GradleMultiDependency dependencies = GradleMultiDependency.matcher()
                        .matcher(new DependencyMatcher(groupId, artifactId, null)).get(getCursor()).orElse(null);
                return dependencies == null ? m : dependencies.map(dep -> align(dep, ctx));
            }

            private boolean ambiguousScope() {
                for (Cursor cursor = getCursor().getParent(); cursor != null; cursor = cursor.getParent()) {
                    if (cursor.getValue() instanceof J.MethodInvocation) {
                        String name = ((J.MethodInvocation) cursor.getValue()).getSimpleName();
                        if (Arrays.asList("allprojects", "subprojects", "project", "buildscript", "constraints").contains(name)) {
                            return true;
                        }
                    }
                }
                return false;
            }

            private J.MethodInvocation align(GradleDependency dependency, ExecutionContext ctx) {
                String current = dependency.getDeclaredVersion();
                String originalRequest = current;
                if (dependency.getVersionVariable() != null) {
                    GradleDependencyConfiguration configuration = project.getConfiguration(dependency.getConfigurationName());
                    Dependency request = configuration == null ? null :
                            configuration.findRequestedDependency(dependency.getGroupId(), dependency.getArtifactId());
                    originalRequest = request == null ? dependency.getVersion() : request.getVersion();
                }
                J.MethodInvocation result = dependency.getTree();
                String target = originalRequest;
                if (!opaqueConfigurations.contains(dependency.getConfigurationName()) &&
                        !dependency.isPlatform() && dependency.getVersionVariable() == null &&
                        BomPinAlignment.isConcreteVersion(current) && !BomPinAlignment.hasVersionBlock(dependency)) {
                    try {
                        String floor = BomPinAlignment.managedVersion(project, dependency.getConfigurationName(),
                                dependency.getResolvedDependency().getRequested(), ctx);
                        if (BomPinAlignment.isConcreteVersion(floor) && new Version(floor).compareTo(new Version(current)) > 0) {
                            result = dependency.withDeclaredVersion(floor).getTree();
                            if (result != dependency.getTree()) {
                                target = floor;
                            }
                        }
                    } catch (MavenDownloadingException ignored) {
                        // Missing provenance is not permission to change a declaration.
                    }
                }
                GroupArtifactVersion request = new GroupArtifactVersion(dependency.getGroupId(), dependency.getArtifactId(), originalRequest);
                requests.computeIfAbsent(dependency.getConfigurationName(), key -> new HashMap<>())
                        .computeIfAbsent(request, key -> new LinkedHashSet<>()).add(target);
                return result;
            }
        };
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public boolean isAcceptable(SourceFile sourceFile, ExecutionContext ctx) {
                return maven.isAcceptable(sourceFile, ctx) || gradle.isAcceptable(sourceFile, ctx);
            }

            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (!(tree instanceof SourceFile)) {
                    return tree;
                }
                SourceFile source = (SourceFile) tree;
                return maven.isAcceptable(source, ctx) ? maven.visit(tree, ctx) :
                        gradle.isAcceptable(source, ctx) ? gradle.visit(tree, ctx) : tree;
            }
        };
    }
}
