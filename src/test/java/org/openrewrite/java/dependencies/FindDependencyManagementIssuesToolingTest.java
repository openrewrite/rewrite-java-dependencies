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

import org.junit.jupiter.api.Test;
import org.openrewrite.SourceFile;
import org.openrewrite.gradle.marker.GradleProject;
import org.openrewrite.java.dependencies.table.DependencyManagementDiagnostics;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openrewrite.gradle.Assertions.buildGradle;
import static org.openrewrite.gradle.toolingapi.Assertions.withToolingApi;
import static org.openrewrite.java.dependencies.table.DependencyManagementDiagnostics.Reason.*;

class FindDependencyManagementIssuesToolingTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new FindDependencyManagementIssues(null, null)).beforeRecipe(withToolingApi());
    }

    @Test
    void ordinaryJacksonBomIsReportedWithoutSourceChanges() {
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement()
            .extracting(DependencyManagementDiagnostics.Row::getReason).isEqualTo(BOM_DECLARED_AS_LIBRARY)),
          buildGradle("""
            plugins { id 'java' }
            repositories { mavenCentral() }
            dependencies { implementation 'com.fasterxml.jackson:jackson-bom:2.16.0' }
            """)
        );
    }

    @Test
    void capturedSpringJunitPin() {
        rewriteRun(
          spec -> spec.recipe(new FindDependencyManagementIssues("org.junit.jupiter", "junit-jupiter-api"))
            .dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
                assertThat(row.getReason()).isEqualTo(PIN_BELOW_BOM);
                assertThat(row.getDeclaredVersion()).isEqualTo("5.9.0");
                assertThat(row.getManagedVersion()).isEqualTo("5.10.0");
                assertThat(row.getBom()).isEqualTo("org.junit:junit-bom:5.10.0");
            })),
          buildGradle(springBuild())
        );
    }

    @Test
    void missingSpringCaptureStaysUnknown() {
        rewriteRun(
          spec -> spec.recipe(new FindDependencyManagementIssues("org.junit.jupiter", "junit-jupiter-api"))
            .beforeRecipe(files -> files.replaceAll(source -> source.getMarkers().findFirst(GradleProject.class)
              .<SourceFile>map(project -> source.withMarkers(source.getMarkers().setByType(project.withSpringDependencyManagementPlugin(null))))
              .orElse(source)))
            .dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement()
              .extracting(DependencyManagementDiagnostics.Row::getReason).isEqualTo(SPRING_MANAGEMENT_UNKNOWN)),
          buildGradle(springBuild())
        );
    }

    @Test
    void configurationSpecificSpringStateIsUnknown() {
        rewriteRun(
          spec -> spec.recipe(new FindDependencyManagementIssues("org.junit.jupiter", "junit-jupiter-api"))
            .dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement()
              .extracting(DependencyManagementDiagnostics.Row::getReason).isEqualTo(SPRING_MANAGEMENT_UNKNOWN)),
          buildGradle(springBuild().replace("imports {", "testImplementation { imports {")
            .replace("5.10.0' }", "5.10.0' } }"))
        );
    }

    @Test
    void nativeInheritedEnforcedPlatformReportsRequestedPin() {
        rewriteRun(
          spec -> spec.recipe(new FindDependencyManagementIssues("org.junit.jupiter", "junit-jupiter-api"))
            .dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
                assertThat(row.getReason()).isEqualTo(PIN_BELOW_BOM);
                assertThat(row.getConfiguration()).isEqualTo("testImplementation");
                assertThat(row.getDeclaredVersion()).isEqualTo("5.9.0");
                assertThat(row.getManagedVersion()).isEqualTo("5.10.0");
            })),
          buildGradle("""
            plugins { id 'java' }
            repositories { mavenCentral() }
            dependencies {
                implementation enforcedPlatform('org.junit:junit-bom:5.10.0')
                testImplementation 'org.junit.jupiter:junit-jupiter-api:5.9.0'
            }
            """)
        );
    }

    private static String springBuild() {
        return """
          plugins {
              id 'java'
              id 'io.spring.dependency-management' version '1.1.7'
          }
          repositories { mavenCentral() }
          dependencyManagement {
              imports { mavenBom 'org.junit:junit-bom:5.10.0' }
          }
          dependencies { testImplementation 'org.junit.jupiter:junit-jupiter-api:5.9.0' }
          """;
    }
}
