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
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.maven.Assertions.pomXml;

class RaiseDependencyVersionsToBomMavenTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RaiseDependencyVersionsToBom("org.junit*", "*"));
    }

    private static String pom(String management, String dependencies) {
        return """
          <project>
            <modelVersion>4.0.0</modelVersion>
            <groupId>com.example</groupId>
            <artifactId>example</artifactId>
            <version>1.0</version>
            <properties><junit.version>5.9.0</junit.version></properties>
            <dependencyManagement>
              <dependencies>
                %s
              </dependencies>
            </dependencyManagement>
            <dependencies>
              %s
            </dependencies>
          </project>
          """.formatted(management, dependencies);
    }

    private static String bom(String version) {
        return """
          <dependency>
            <groupId>org.junit</groupId>
            <artifactId>junit-bom</artifactId>
            <version>%s</version>
            <type>pom</type>
            <scope>import</scope>
          </dependency>
          """.formatted(version).strip();
    }

    private static String dependency(String artifact, String version) {
        return "<dependency><groupId>org.junit.jupiter</groupId><artifactId>" + artifact + "</artifactId>" +
               (version.isEmpty() ? "" : "<version>" + version + "</version>") + "</dependency>";
    }

    @DocumentExample
    @Test
    void raisesOnlyExistingLiteralPinsAcrossVersionLines() {
        String before = pom(bom("5.10.0"), dependency("junit-jupiter-api", "5.9.0") + "\n" +
          dependency("junit-jupiter-engine", "") + "\n" + dependency("junit-jupiter-params", "${junit.version}"));
        rewriteRun(pomXml(before, before.replace("<version>5.9.0</version>", "<version>5.10.0</version>")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.10.0", "5.10.1", "[5.9.0,5.9.3]", "${junit.version}", ""})
    void leavesHigherEqualAndNonLiteralVersions(String version) {
        rewriteRun(pomXml(pom(bom("5.10.0"), dependency("junit-jupiter-api", version))));
    }

    @Test
    void leavesExplicitManagementWithoutBomProvenance() {
        rewriteRun(pomXml(pom(dependency("junit-jupiter-api", "5.10.0"), dependency("junit-jupiter-api", "5.9.0"))));
    }

    @Test
    void leavesUnmanagedPin() {
        rewriteRun(pomXml(pom("", dependency("junit-jupiter-api", "5.9.0"))));
    }

    @Test
    void usesEffectiveImportPrecedence() {
        String before = pom(bom("5.10.0") + "\n" + bom("5.9.3"), dependency("junit-jupiter-api", "5.9.0"));
        rewriteRun(pomXml(before, before.replace("<version>5.9.0</version>", "<version>5.10.0</version>")));
    }

    @Test
    void respectsCoordinateGlobs() {
        rewriteRun(spec -> spec.recipe(new RaiseDependencyVersionsToBom("com.other*", "*")),
          pomXml(pom(bom("5.10.0"), dependency("junit-jupiter-api", "5.9.0"))));
    }

    @Test
    void usesInheritedImportedBom() {
        String parent = pom(bom("5.10.0"), "").replace("<artifactId>example</artifactId>",
          "<artifactId>parent</artifactId><packaging>pom</packaging>");
        String before = """
          <project>
            <modelVersion>4.0.0</modelVersion>
            <parent>
              <groupId>com.example</groupId>
              <artifactId>parent</artifactId>
              <version>1.0</version>
            </parent>
            <artifactId>child</artifactId>
            <dependencies>
              <dependency>
                <groupId>org.junit.jupiter</groupId>
                <artifactId>junit-jupiter-api</artifactId>
                <version>5.9.0</version>
              </dependency>
            </dependencies>
          </project>
          """;
        rewriteRun(pomXml(parent), pomXml(before, before.replace("5.9.0", "5.10.0"), source -> source.path("child/pom.xml")));
    }

    @Test
    void raisesSnakeYamlOnlyBelowImportedBootBom() {
        String before = pom(bom("3.5.0").replace("org.junit", "org.springframework.boot").replace("junit-bom", "spring-boot-dependencies"),
          dependency("snakeyaml", "2.0").replace("org.junit.jupiter", "org.yaml"));
        rewriteRun(spec -> spec.recipe(new RaiseDependencyVersionsToBom("org.yaml", "snakeyaml")),
          pomXml(before, before.replace("<version>2.0</version>", "<version>2.4</version>")));
    }
}
