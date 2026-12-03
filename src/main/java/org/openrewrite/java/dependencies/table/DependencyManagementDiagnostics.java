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
package org.openrewrite.java.dependencies.table;

import com.fasterxml.jackson.annotation.JsonIgnoreType;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.Column;
import org.openrewrite.DataTable;
import org.openrewrite.Recipe;

@JsonIgnoreType
public class DependencyManagementDiagnostics extends DataTable<DependencyManagementDiagnostics.Row> {
    public DependencyManagementDiagnostics(Recipe recipe) {
        super(recipe, "Dependency management diagnostics",
                "Current dependency-management findings. Requested versions are not necessarily resolved versions. " +
                "These findings do not establish that an earlier upgrade caused a problem.");
    }

    public enum Reason {
        PIN_BELOW_BOM,
        BOM_UNRESOLVABLE,
        BOM_DECLARED_AS_LIBRARY,
        VERSIONLESS_WITHOUT_MANAGEMENT,
        MANAGEMENT_UNKNOWN,
        SPRING_MANAGEMENT_UNKNOWN
    }

    @Value
    public static class Row {
        @Column(displayName = "Source path", description = "The build file inspected.")
        String sourcePath;
        @Column(displayName = "Configuration", description = "The Gradle configuration, if applicable.")
        @Nullable
        String configuration;
        @Column(displayName = "Reason", description = "The stable code describing the current finding.")
        Reason reason;
        @Column(displayName = "Dependency", description = "The affected group and artifact, when known.")
        @Nullable
        String dependency;
        @Column(displayName = "Declared version", description = "The literal requested version, not the resolved version.")
        @Nullable
        String declaredVersion;
        @Column(displayName = "BOM", description = "The supplying or inspected BOM coordinate and version, when known.")
        @Nullable
        String bom;
        @Column(displayName = "Managed version", description = "The current BOM-managed version, when its provenance can be established.")
        @Nullable
        String managedVersion;
        @Column(displayName = "Message", description = "The evidence, its limits and a possible next step.")
        String message;
    }
}
