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
import org.openrewrite.java.dependencies.table.DependencyManagementDiagnostics;
import org.openrewrite.maven.tree.Version;
import org.openrewrite.semver.Semver;

import static org.openrewrite.internal.StringUtils.matchesGlob;

final class ManagementInspectionSupport {
    private final DependencyManagementDiagnostics table;
    private final String group;
    private final String artifact;

    ManagementInspectionSupport(DependencyManagementDiagnostics table, @Nullable String group, @Nullable String artifact) {
        this.table = table;
        this.group = group == null ? "*" : group;
        this.artifact = artifact == null ? "*" : artifact;
    }

    boolean matches(@Nullable String groupId, String artifactId) {
        return matchesGlob(groupId, group) && matchesGlob(artifactId, artifact);
    }

    static boolean literal(@Nullable String version) {
        return version != null && !version.contains("$") && !version.contains("+") && !version.contains("[") &&
               !version.contains("(") && !version.contains("]") && !version.contains(")") && !version.contains(",") &&
               !version.startsWith("latest.") && Semver.isVersion(version);
    }

    static boolean below(@Nullable String requested, @Nullable String managed) {
        return literal(requested) && literal(managed) && new Version(requested).compareTo(new Version(managed)) < 0;
    }

    void row(ExecutionContext ctx, String path, @Nullable String configuration, DependencyManagementDiagnostics.Reason reason,
             @Nullable String dependency, @Nullable String declared, @Nullable String bom, @Nullable String managed, String message) {
        table.insertRow(ctx, new DependencyManagementDiagnostics.Row(path, configuration, reason, dependency, declared, bom, managed, message));
    }
}
