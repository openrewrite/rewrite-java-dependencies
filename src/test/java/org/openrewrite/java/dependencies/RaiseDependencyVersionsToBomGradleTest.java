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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openrewrite.DocumentExample;
import org.openrewrite.gradle.marker.GradleDependencyConfiguration;
import org.openrewrite.gradle.marker.GradleProject;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openrewrite.gradle.Assertions.*;
import static org.openrewrite.gradle.toolingapi.Assertions.withToolingApi;
import static org.openrewrite.toml.Assertions.toml;

class RaiseDependencyVersionsToBomGradleTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.beforeRecipe(withToolingApi()).recipe(new RaiseDependencyVersionsToBom("org.junit*", "*"));
    }

    @DocumentExample
    @ParameterizedTest
    @ValueSource(strings = {"platform", "enforcedPlatform"})
    void raisesLiteralToInheritedPlatformFloor(String platform) {
        String before = """
          plugins { id 'java' }
          repositories { mavenCentral() }
          dependencies {
            implementation %s('org.junit:junit-bom:5.10.0')
            testImplementation 'org.junit.jupiter:junit-jupiter-api:5.9.0'
          }
          """.formatted(platform);
        rewriteRun(buildGradle(before, before.replace("junit-jupiter-api:5.9.0", "junit-jupiter-api:5.10.0"),
          source -> source.afterRecipe(after -> {
              GradleProject project = after.getMarkers().findFirst(GradleProject.class).orElseThrow();
              assertThat(project.getConfiguration("testImplementation").findRequestedDependency("org.junit.jupiter", "junit-jupiter-api").getVersion())
                .isEqualTo("5.10.0");
              assertThat(project.getConfiguration("testCompileClasspath").findResolvedDependency("org.junit.jupiter", "junit-jupiter-api").getVersion())
                .isEqualTo("5.10.0");
          })));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void retainsSkippedSameGavRequestAlongsideAlignedLiteral(boolean variable) {
        String skipped = variable ? "\"org.junit.jupiter:junit-jupiter-api:$junitVersion\"" : "'org.junit.jupiter:junit-jupiter-api'";
        String before = """
          plugins { id 'java' }
          repositories { mavenCentral() }
          def junitVersion = '5.9.0'
          dependencies {
            implementation platform('org.junit:junit-bom:5.10.0')
            implementation %s
            compileOnly 'org.junit.jupiter:junit-jupiter-api:5.9.0'
          }
          """.formatted(skipped);
        rewriteRun(buildGradle(before, before.replace("junit-jupiter-api:5.9.0", "junit-jupiter-api:5.10.0"),
          source -> source.afterRecipe(after -> {
              GradleProject project = after.getMarkers().findFirst(GradleProject.class).orElseThrow();
              assertThat(project.getConfiguration("implementation").findRequestedDependency("org.junit.jupiter", "junit-jupiter-api").getVersion())
                .isEqualTo(variable ? "5.9.0" : null);
              assertThat(project.getConfiguration("compileOnly").findRequestedDependency("org.junit.jupiter", "junit-jupiter-api").getVersion())
                .isEqualTo("5.10.0");
              GradleDependencyConfiguration classpath = project.getConfiguration("compileClasspath");
              assertThat(classpath.getRequested()).filteredOn(request -> "junit-jupiter-api".equals(request.getArtifactId()))
                .extracting(request -> request.getVersion()).containsExactlyInAnyOrder(variable ? "5.9.0" : null, "5.10.0");
              assertThat(classpath.getDirectResolved()).filteredOn(request -> "junit-jupiter-api".equals(request.getArtifactId()))
                .extracting(request -> request.getVersion()).containsExactly("5.10.0");
          })));
    }

    @Test
    void leavesOtherVersionOwnersAndHigherPins() {
        String before = """
          plugins { id 'java' }
          repositories { mavenCentral() }
          def junitVersion = '5.9.0'
          dependencies {
            implementation platform('org.junit:junit-bom:5.10.0')
            implementation 'org.junit.jupiter:junit-jupiter-api:5.9.0'
            implementation 'org.junit.jupiter:junit-jupiter-engine'
            implementation "org.junit.jupiter:junit-jupiter-params:$junitVersion"
            testImplementation 'org.junit.jupiter:junit-jupiter:5.10.1'
          }
          """;
        rewriteRun(buildGradle(before, before.replace("junit-jupiter-api:5.9.0", "junit-jupiter-api:5.10.0"),
          source -> source.afterRecipe(after -> {
              GradleDependencyConfiguration configuration = after.getMarkers().findFirst(GradleProject.class).orElseThrow().getConfiguration("implementation");
              assertThat(configuration.findRequestedDependency("org.junit.jupiter", "junit-jupiter-engine").getVersion()).isNull();
              assertThat(configuration.findRequestedDependency("org.junit.jupiter", "junit-jupiter-params").getVersion()).isEqualTo("5.9.0");
          })));
    }

    @ParameterizedTest
    @ValueSource(strings = {
      "",
      "constraints { implementation 'org.junit.jupiter:junit-jupiter-api:5.10.0' }",
      "implementation platform('org.junit:junit-bom:5.9.3'); implementation platform('org.junit:junit-bom:5.10.0')",
      "implementation platform('org.example:missing-bom:99.0')"
    })
    void skipsMissingOrAmbiguousBomManagement(String management) {
        rewriteRun(buildGradle("""
          plugins { id 'java' }
          repositories { mavenCentral() }
          dependencies {
            %s
            implementation 'org.junit.jupiter:junit-jupiter-api:5.9.0'
          }
          """.formatted(management)));
    }

    @Test
    void skipsRichVersions() {
        rewriteRun(buildGradle("""
          plugins { id 'java' }
          repositories { mavenCentral() }
          dependencies {
            implementation platform('org.junit:junit-bom:5.10.0')
            implementation('org.junit.jupiter:junit-jupiter-api:5.9.0') {
              version { strictly '5.9.0' }
            }
          }
          """));
    }

    @Test
    void raisesKotlinLiteralPin() {
        String before = """
          plugins { java }
          repositories { mavenCentral() }
          dependencies {
              implementation(platform("org.junit:junit-bom:5.10.0"))
              implementation("org.junit.jupiter:junit-jupiter-api:5.9.0")
          }
          """;
        rewriteRun(buildGradleKts(before, before.replace("junit-jupiter-api:5.9.0", "junit-jupiter-api:5.10.0")));
    }

    @Test
    void raisesMapLiteralPin() {
        String before = """
          plugins { id 'java' }
          repositories { mavenCentral() }
          dependencies {
            implementation platform('org.junit:junit-bom:5.10.0')
            implementation group: 'org.junit.jupiter', name: 'junit-jupiter-api', version: '5.9.0'
          }
          """;
        rewriteRun(buildGradle(before, before.replace("version: '5.9.0'", "version: '5.10.0'")));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void requiresCorroboratedSpringImport(boolean imported) {
        String before = """
          plugins {
            id 'java'
            id 'io.spring.dependency-management' version '1.1.7'
          }
          repositories { mavenCentral() }
          dependencyManagement {
            %s
          }
          dependencies {
            implementation 'org.junit.jupiter:junit-jupiter-api:5.9.0'
          }
          """.formatted(imported ? "imports { mavenBom 'org.junit:junit-bom:5.10.0' }" :
          "dependencies { dependency 'org.junit.jupiter:junit-jupiter-api:5.10.0' }");
        rewriteRun(buildGradle(before, source -> {
            if (imported) {
                source.after(actual -> before.replace("junit-jupiter-api:5.9.0", "junit-jupiter-api:5.10.0"));
            }
        }));
    }
    @Test
    void leavesCatalogAndItsRequestWhenAnotherPinChanges() {
        String before = """
          plugins { id 'java' }
          repositories { mavenCentral() }
          dependencies {
            implementation platform('org.junit:junit-bom:5.10.0')
            implementation libs.junit.api
            compileOnly 'org.junit.jupiter:junit-jupiter-api:5.9.0'
          }
          """;
        rewriteRun(
          settingsGradle("rootProject.name = 'catalog-test'"),
          toml("""
            [versions]
            junit = "5.9.0"
            [libraries]
            junit-api = { module = "org.junit.jupiter:junit-jupiter-api", version.ref = "junit" }
            """, source -> source.path("gradle/libs.versions.toml")),
          buildGradle(before, before.replace("junit-jupiter-api:5.9.0", "junit-jupiter-api:5.10.0"),
            source -> source.afterRecipe(after -> {
                GradleProject project = after.getMarkers().findFirst(GradleProject.class).orElseThrow();
                assertThat(project.getConfiguration("implementation").findRequestedDependency("org.junit.jupiter", "junit-jupiter-api").getVersion())
                  .isEqualTo("5.9.0");
                assertThat(project.getConfiguration("compileClasspath").getRequested())
                  .filteredOn(request -> "junit-jupiter-api".equals(request.getArtifactId()))
                  .extracting(request -> request.getVersion()).containsExactlyInAnyOrder("5.9.0", "5.10.0");
            }))
        );
    }

    @Test
    void skipsAmbiguousDeclarationOwnershipWithinOneConfiguration() {
        rewriteRun(
          settingsGradle("rootProject.name = 'catalog-test'"),
          toml("""
            [libraries]
            junit-api = { module = "org.junit.jupiter:junit-jupiter-api", version = "5.9.0" }
            """, source -> source.path("gradle/libs.versions.toml")),
          buildGradle("""
            plugins { id 'java' }
            repositories { mavenCentral() }
            dependencies {
              implementation platform('org.junit:junit-bom:5.10.0')
              implementation libs.junit.api
              implementation 'org.junit.jupiter:junit-jupiter-api:5.9.0'
            }
            """)
        );
    }

    @Test
    void skipsInconsistentConsumerManagement() {
        rewriteRun(buildGradle("""
          plugins { id 'java' }
          repositories { mavenCentral() }
          dependencies {
            compileOnly platform('org.junit:junit-bom:5.10.0')
            runtimeOnly platform('org.junit:junit-bom:5.9.3')
            implementation 'org.junit.jupiter:junit-jupiter-api:5.9.0'
          }
          """));
    }

    @Test
    void skipsUncorroboratedSpringOverride() {
        rewriteRun(buildGradle("""
          plugins {
            id 'java'
            id 'io.spring.dependency-management' version '1.1.7'
          }
          repositories { mavenCentral() }
          dependencyManagement {
            imports { mavenBom 'org.junit:junit-bom:5.10.0' }
            dependencies { dependency 'org.junit.jupiter:junit-jupiter-api:5.10.1' }
          }
          dependencies {
            implementation 'org.junit.jupiter:junit-jupiter-api:5.9.0'
          }
          """));
    }

}
