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
import org.openrewrite.ExecutionContext;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.gradle.marker.*;
import org.openrewrite.HttpSenderExecutionContextView;
import org.openrewrite.test.MockHttpSender;
import org.openrewrite.java.dependencies.table.DependencyManagementDiagnostics;
import org.openrewrite.maven.MavenExecutionContextView;
import org.openrewrite.maven.MavenParser;
import org.openrewrite.maven.cache.InMemoryMavenPomCache;
import org.openrewrite.maven.tree.*;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import java.io.ByteArrayInputStream;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.openrewrite.gradle.Assertions.buildGradle;
import static org.openrewrite.java.dependencies.table.DependencyManagementDiagnostics.Reason.*;
import static org.openrewrite.maven.Assertions.pomXml;
import static org.openrewrite.xml.Assertions.xml;

class FindDependencyManagementIssuesTest implements RewriteTest {
    private static final MavenRepository REPOSITORY = MavenRepository.builder()
      .id("inspection-test").uri("https://inspection.invalid").knownToExist(true).build();

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new FindDependencyManagementIssues(null, null))
          .executionContext(repositoryContext())
          .parser(MavenParser.builder().skipDependencyResolution(true));
    }

    @DocumentExample
    @Test
    void mavenLiteralPinUsesEffectiveBomProvenanceWithoutEditingSource() {
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
              assertThat(row.getReason()).isEqualTo(PIN_BELOW_BOM);
              assertThat(row.getDependency()).isEqualTo("com.acme:core");
              assertThat(row.getDeclaredVersion()).isEqualTo("1.0.0");
              assertThat(row.getManagedVersion()).isEqualTo("2.0.0");
              assertThat(row.getBom()).isEqualTo("com.acme:acme-bom:2.0.0");
          })),
          pomXml(maven("1.0.0", ""))
        );
    }

    @Test
    void mavenDirectManagementOverridesBom() {
        rewriteRun(
          spec -> spec.afterRecipe(run -> assertThat(run.getDataTable(DependencyManagementDiagnostics.class.getName())).isNull()),
          pomXml(maven("1.0.0", """
            <dependency><groupId>com.acme</groupId><artifactId>core</artifactId><version>0.5.0</version></dependency>
            """))
        );
    }

    @Test
    void mavenPropertyPinIsNotALiteralPin() {
        rewriteRun(
          spec -> spec.afterRecipe(run -> assertThat(run.getDataTable(DependencyManagementDiagnostics.class.getName())).isNull()),
          pomXml(maven("${core.version}", "").replace("<dependencyManagement>",
            "<properties><core.version>1.0.0</core.version></properties><dependencyManagement>"))
        );
    }

    @Test
    void mavenVersionlessWithoutManagementIsACurrentFinding() {
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
              assertThat(row.getReason()).isEqualTo(VERSIONLESS_WITHOUT_MANAGEMENT);
              assertThat(row.getBom()).isNull();
              assertThat(row.getManagedVersion()).isNull();
          })),
          pomXml("""
            <project>
              <modelVersion>4.0.0</modelVersion>
              <groupId>com.acme</groupId><artifactId>application</artifactId><version>1</version>
              <dependencies><dependency><groupId>com.acme</groupId><artifactId>core</artifactId></dependency></dependencies>
            </project>
            """)
        );
    }

    @Test
    void versionlessMavenDependencyManagedByBomIsFine() {
        rewriteRun(
          spec -> spec.afterRecipe(run -> assertThat(run.getDataTable(DependencyManagementDiagnostics.class.getName())).isNull()),
          pomXml(maven("1.0.0", "").replace("<version>1.0.0</version>", ""))
        );
    }

    @Test
    void missingMavenModelCanReportAnUnresolvableLiteralImport() {
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
              assertThat(row.getReason()).isEqualTo(BOM_UNRESOLVABLE);
              assertThat(row.getBom()).isEqualTo("com.acme:acme-bom:99.0.0");
          })),
          xml(maven("1.0.0", "").replace("<version>2.0.0</version>", "<version>99.0.0</version>"), s -> s.path("pom.xml"))
        );
    }

    @Test
    void scopeCanSelectTheSupplyingBom() {
        rewriteRun(
          spec -> spec.recipe(new FindDependencyManagementIssues("com.*", "*-bom"))
            .dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement()
              .extracting(DependencyManagementDiagnostics.Row::getReason).isEqualTo(PIN_BELOW_BOM)),
          pomXml(maven("1.0.0", ""))
        );
    }

    @Test
    void unrelatedScopeProducesNoRows() {
        rewriteRun(
          spec -> spec.recipe(new FindDependencyManagementIssues("unrelated", "*"))
            .afterRecipe(run -> assertThat(run.getDataTable(DependencyManagementDiagnostics.class.getName())).isNull()),
          pomXml(maven("1.0.0", ""))
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"platform", "enforcedPlatform"})
    void nativeLiteralPinIsReportedEvenWhenPlatformDeterminesResolution(String platform) {
        var project = project(List.of(bom("2.0.0", platform), dependency("core", "1.0.0")), List.of(), null);
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
              assertThat(row.getReason()).isEqualTo(PIN_BELOW_BOM);
              assertThat(row.getDeclaredVersion()).isEqualTo("1.0.0");
              assertThat(row.getManagedVersion()).isEqualTo("2.0.0");
              assertThat(row.getMessage()).contains("not necessarily the resolved version");
          })),
          buildGradle("""
            dependencies {
                implementation %s('com.acme:acme-bom:2.0.0')
                implementation 'com.acme:core:1.0.0'
            }
            """.formatted(platform), s -> s.markers(project))
        );
    }

    @Test
    void nativePlatformsSelectHighestVersionInsteadOfMavenFirstImport() {
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
              assertThat(row.getManagedVersion()).isEqualTo("3.0.0");
              assertThat(row.getBom()).isEqualTo("com.acme:acme-bom:3.0.0");
          })),
          buildGradle("dependencies { implementation 'com.acme:core:1.0.0' }", s -> s.markers(
            project(List.of(bom("2.0.0", "platform"), bom("3.0.0", "platform"), dependency("core", "1.0.0")), List.of(), null)))
        );
    }

    @Test
    void higherNativeConstraintPreventsAttributingItsVersionToBom() {
        rewriteRun(
          spec -> spec.afterRecipe(run -> assertThat(run.getDataTable(DependencyManagementDiagnostics.class.getName())).isNull()),
          buildGradle("dependencies { implementation 'com.acme:core:1.0.0' }", s -> s.markers(
            project(List.of(bom("2.0.0", "platform"), dependency("core", "1.0.0")),
              List.of(GradleDependencyConstraint.builder().groupId("com.acme").artifactId("core").requiredVersion("3.0.0").build()), null)))
        );
    }

    @Test
    void strictNativeConstraintConflictingWithBomIsUnknown() {
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement()
            .extracting(DependencyManagementDiagnostics.Row::getReason).isEqualTo(MANAGEMENT_UNKNOWN)),
          buildGradle("dependencies { implementation 'com.acme:core:1.0.0' }", s -> s.markers(
            project(List.of(bom("2.0.0", "platform"), dependency("core", "1.0.0")),
              List.of(GradleDependencyConstraint.builder().groupId("com.acme").artifactId("core").strictVersion("1.0.0").build()), null)))
        );
    }

    @Test
    void detectsBomDeclaredAsOrdinaryLibraryWithoutKnownFamilyList() {
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
              assertThat(row.getReason()).isEqualTo(BOM_DECLARED_AS_LIBRARY);
              assertThat(row.getBom()).isEqualTo("com.acme:acme-bom:2.0.0");
          })),
          buildGradle("dependencies { implementation 'com.acme:acme-bom:2.0.0' }", s -> s.markers(
            project(List.of(dependency("acme-bom", "2.0.0")), List.of(), null)))
        );
    }

    @Test
    void unresolvableNativeImportIsReportedWithoutAnyDirectLibrary() {
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement()
            .extracting(DependencyManagementDiagnostics.Row::getReason).isEqualTo(BOM_UNRESOLVABLE)),
          buildGradle("dependencies { implementation platform('com.acme:acme-bom:99.0.0') }", s -> s.markers(
            project(List.of(bom("99.0.0", "platform")), List.of(), null)))
        );
    }

    @Test
    void springLastImportWinsRatherThanHighestVersion() {
        var spring = SpringDependencyManagementPlugin.builder()
          .importedBoms(List.of(new GroupArtifactVersion("com.acme", "acme-bom", "3.0.0"),
            new GroupArtifactVersion("com.acme", "acme-bom", "2.0.0")))
          .managedVersions(Map.of("com.acme:core", "2.0.0")).build();
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
              assertThat(row.getReason()).isEqualTo(PIN_BELOW_BOM);
              assertThat(row.getManagedVersion()).isEqualTo("2.0.0");
          })),
          buildGradle("dependencies { implementation 'com.acme:core:1.0.0' }", s -> s.markers(
            project(List.of(dependency("core", "1.0.0")), List.of(), spring)))
        );
    }

    @Test
    void capturedSpringPropertyOverrideIsVerifiedAgainstManagedVersions() {
        var spring = SpringDependencyManagementPlugin.builder()
          .importedBoms(List.of(new GroupArtifactVersion("com.acme", "acme-bom", "2.0.0")))
          .importedProperties(Map.of("core.version", "3.0.0"))
          .managedVersions(Map.of("com.acme:core", "3.0.0")).build();
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
              assertThat(row.getReason()).isEqualTo(PIN_BELOW_BOM);
              assertThat(row.getManagedVersion()).isEqualTo("3.0.0");
          })),
          buildGradle("dependencies { implementation 'com.acme:core:1.0.0' }", s -> s.markers(
            project(List.of(dependency("core", "1.0.0")), List.of(), spring)))
        );
    }

    @Test
    void unknownExternalSpringOverrideIsNotGuessed() {
        var spring = SpringDependencyManagementPlugin.builder()
          .importedBoms(List.of(new GroupArtifactVersion("com.acme", "acme-bom", "2.0.0")))
          .managedVersions(Map.of("com.acme:core", "9.0.0")).build();
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
              assertThat(row.getReason()).isEqualTo(SPRING_MANAGEMENT_UNKNOWN);
              assertThat(row.getManagedVersion()).isNull();
              assertThat(row.getBom()).isNull();
          })),
          buildGradle("dependencies { implementation 'com.acme:core:1.0.0' }", s -> s.markers(
            project(List.of(dependency("core", "1.0.0")), List.of(), spring)))
        );
    }

    @Test
    void emptyCapturedSpringStateIsUnknown() {
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement()
            .extracting(DependencyManagementDiagnostics.Row::getReason).isEqualTo(SPRING_MANAGEMENT_UNKNOWN)),
          buildGradle("dependencies { implementation 'com.acme:core:1.0.0' }", s -> s.markers(
            project(List.of(dependency("core", "1.0.0")), List.of(), SpringDependencyManagementPlugin.builder().build())))
        );
    }

    @Test
    void exposesOnlyCoordinateOptionsAndPrimaryTable() {
        var descriptor = new FindDependencyManagementIssues(null, null).getDescriptor();
        assertThat(descriptor.getOptions()).extracting("name").containsExactly("groupId", "artifactId");
        assertThat(descriptor.getDataTables()).extracting("name").contains(DependencyManagementDiagnostics.class.getName());
    }

    @Test
    void inheritedMavenBomRetainsProvenance() {
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
              assertThat(row.getReason()).isEqualTo(PIN_BELOW_BOM);
              assertThat(row.getBom()).isEqualTo("com.acme:acme-bom:2.0.0");
          })),
          pomXml("""
            <project>
              <modelVersion>4.0.0</modelVersion>
              <parent><groupId>com.acme</groupId><artifactId>parent</artifactId><version>1</version></parent>
              <artifactId>child</artifactId>
              <dependencies><dependency><groupId>com.acme</groupId><artifactId>core</artifactId><version>1.0.0</version></dependency></dependencies>
            </project>
            """)
        );
    }

    @Test
    void propertyOwnedBomLibraryCanStillBeInspected() {
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement().satisfies(row -> {
              assertThat(row.getReason()).isEqualTo(BOM_DECLARED_AS_LIBRARY);
              assertThat(row.getDeclaredVersion()).isNull();
              assertThat(row.getBom()).isEqualTo("com.acme:acme-bom:2.0.0");
          })),
          buildGradle("""
            ext.bomVersion = '2.0.0'
            dependencies { implementation "com.acme:acme-bom:$bomVersion" }
            """, s -> s.markers(project(List.of(dependency("acme-bom", "2.0.0")), List.of(), null)))
        );
    }

    @Test
    void springWithoutConfigurationResolutionEvidenceIsUnknown() {
        var spring = SpringDependencyManagementPlugin.builder()
          .importedBoms(List.of(new GroupArtifactVersion("com.acme", "acme-bom", "2.0.0")))
          .managedVersions(Map.of("com.acme:core", "2.0.0")).build();
        var project = project(List.of(dependency("core", "1.0.0")), List.of(), spring);
        var configuration = project.getConfiguration("implementation");
        assertThat(configuration).isNotNull();
        var withoutResolution = project.withNameToConfiguration(Map.of("implementation", configuration.withCanBeResolved(false)));
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows).singleElement()
            .extracting(DependencyManagementDiagnostics.Row::getReason).isEqualTo(SPRING_MANAGEMENT_UNKNOWN)),
          buildGradle("dependencies { implementation 'com.acme:core:1.0.0' }", s -> s.markers(withoutResolution))
        );
    }

    @Test
    void unresolvableSpringImportIsReportedWithoutLibraries() {
        var spring = SpringDependencyManagementPlugin.builder()
          .importedBoms(List.of(new GroupArtifactVersion("com.acme", "acme-bom", "99.0.0")))
          .managedVersions(Map.of("com.acme:core", "2.0.0")).build();
        rewriteRun(
          spec -> spec.dataTable(DependencyManagementDiagnostics.Row.class, rows -> assertThat(rows)
            .extracting(DependencyManagementDiagnostics.Row::getReason)
            .contains(BOM_UNRESOLVABLE).doesNotContain(PIN_BELOW_BOM)),
          buildGradle("dependencies { }", s -> s.markers(project(List.of(), List.of(), spring)))
        );
    }

    @Test
    void versionedLibraryOutsideSpringManagementIsNotAnIssue() {
        var spring = SpringDependencyManagementPlugin.builder()
          .importedBoms(List.of(new GroupArtifactVersion("com.acme", "acme-bom", "2.0.0")))
          .managedVersions(Map.of("com.acme:core", "2.0.0")).build();
        rewriteRun(
          spec -> spec.afterRecipe(run -> assertThat(run.getDataTable(DependencyManagementDiagnostics.class.getName())).isNull()),
          buildGradle("dependencies { implementation 'com.acme:standalone:1.0.0' }", s -> s.markers(
            project(List.of(dependency("standalone", "1.0.0")), List.of(), spring)))
        );
    }

    private static String maven(String version, String extraManagement) {
        return """
          <project>
            <modelVersion>4.0.0</modelVersion>
            <groupId>com.acme</groupId><artifactId>application</artifactId><version>1</version>
            <dependencyManagement><dependencies>
              <dependency>
                <groupId>com.acme</groupId><artifactId>acme-bom</artifactId><version>2.0.0</version>
                <type>pom</type><scope>import</scope>
              </dependency>
              %s
            </dependencies></dependencyManagement>
            <dependencies>
              <dependency><groupId>com.acme</groupId><artifactId>core</artifactId><version>%s</version></dependency>
            </dependencies>
          </project>
          """.formatted(extraManagement, version);
    }

    private static Dependency dependency(String artifact, String version) {
        return Dependency.builder().gav(new GroupArtifactVersion("com.acme", artifact, version)).scope("implementation").build();
    }

    private static Dependency bom(String version, String platform) {
        return dependency("acme-bom", version).withAttributes(Map.of("org.gradle.category",
          "enforcedPlatform".equals(platform) ? "enforced-platform" : "platform"));
    }

    private static GradleProject project(List<Dependency> dependencies, List<GradleDependencyConstraint> constraints,
                                         SpringDependencyManagementPlugin spring) {
        List<ResolvedDependency> resolved = dependencies.stream().map(d -> ResolvedDependency.builder()
          .repository(REPOSITORY).gav(new ResolvedGroupArtifactVersion(null, d.getGroupId(), d.getArtifactId(), d.getVersion(), null))
          .requested(d).depth(0).build()).toList();
        var implementation = GradleDependencyConfiguration.builder().name("implementation").isCanBeDeclared(true).isCanBeResolved(true)
          .extendsFrom(List.of()).requested(dependencies).directResolved(resolved).constraints(constraints).build();
        return GradleProject.builder().mavenRepositories(List.of(REPOSITORY))
          .nameToConfiguration(Map.of("implementation", implementation)).springDependencyManagementPlugin(spring).build();
    }

    private static ExecutionContext repositoryContext() {
        ExecutionContext ctx = new InMemoryExecutionContext();
        MavenExecutionContextView.view(ctx).setPomCache(new InMemoryMavenPomCache()).setRepositories(List.of(REPOSITORY));
        HttpSenderExecutionContextView.view(ctx).setHttpSender(request -> {
            String path = request.getUrl().getPath();
            String body;
            if (path.endsWith("/parent-1.pom")) {
                body = maven("1.0.0", "").replace("<artifactId>application</artifactId>", "<artifactId>parent</artifactId><packaging>pom</packaging>");
            } else if (path.endsWith("/acme-bom-2.0.0.pom") || path.endsWith("/acme-bom-3.0.0.pom")) {
                String version = path.endsWith("/acme-bom-2.0.0.pom") ? "2.0.0" : "3.0.0";
                body = """
                  <project>
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.acme</groupId><artifactId>acme-bom</artifactId><version>%s</version><packaging>pom</packaging>
                    <properties><core.version>%s</core.version></properties>
                    <dependencyManagement><dependencies><dependency>
                      <groupId>com.acme</groupId><artifactId>core</artifactId><version>${core.version}</version>
                    </dependency></dependencies></dependencyManagement>
                  </project>
                  """.formatted(version, version);
            } else if (path.endsWith("/core-1.0.0.pom")) {
                body = """
                  <project><modelVersion>4.0.0</modelVersion><groupId>com.acme</groupId><artifactId>core</artifactId><version>1.0.0</version></project>
                  """;
            } else {
                return new MockHttpSender(404).send(request);
            }
            return new MockHttpSender(() -> new ByteArrayInputStream(body.getBytes(UTF_8))).send(request);
        });
        return ctx;
    }
}
