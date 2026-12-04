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
import org.openrewrite.gradle.marker.GradleProject;
import org.openrewrite.java.dependencies.table.DependencyManagementDiagnostics;
import org.openrewrite.java.tree.JavaSourceFile;
import org.openrewrite.xml.tree.Xml;

@Value
@EqualsAndHashCode(callSuper = false)
public class FindDependencyManagementIssues extends Recipe {
    transient DependencyManagementDiagnostics diagnostics = new DependencyManagementDiagnostics(this);

    @Option(displayName = "Group ID", description = "Group glob for dependencies or BOMs to inspect. Defaults to `*`.",
            example = "com.fasterxml.jackson.*", required = false)
    @Nullable
    String groupId;

    @Option(displayName = "Artifact ID", description = "Artifact glob for dependencies or BOMs to inspect. Defaults to `*`.",
            example = "*", required = false)
    @Nullable
    String artifactId;

    String displayName = "Find dependency management issues";
    String description = "Inspect current Maven and Gradle dependency management without modifying source files. " +
            "Reports direct literal pins below BOM management, unresolvable BOM imports, Gradle BOMs declared as libraries, " +
            "and versionless declarations without management where verifiable. May request BOM POMs from repositories. " +
            "Incomplete or unverified Spring management is reported as unknown. No historical cause is inferred.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof Xml.Document && "project".equals(((Xml.Document) tree).getRoot().getName())) {
                    new MavenManagementInspection(diagnostics, groupId, artifactId).visit(tree, ctx);
                } else if (tree instanceof JavaSourceFile) {
                    JavaSourceFile source = (JavaSourceFile) tree;
                    GradleProject project = source.getMarkers().findFirst(GradleProject.class).orElse(null);
                    if (project != null && (source.getSourcePath().toString().endsWith(".gradle") ||
                                           source.getSourcePath().toString().endsWith(".gradle.kts"))) {
                        new GradleManagementInspection(diagnostics, groupId, artifactId).inspect(source, project, ctx);
                    }
                }
                return tree;
            }
        };
    }
}
