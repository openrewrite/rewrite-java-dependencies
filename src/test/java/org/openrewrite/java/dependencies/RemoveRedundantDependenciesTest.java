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

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.openrewrite.DocumentExample;
import org.openrewrite.Issue;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openrewrite.gradle.Assertions.buildGradle;
import static org.openrewrite.gradle.Assertions.buildGradleKts;
import static org.openrewrite.gradle.toolingapi.Assertions.withToolingApi;
import static org.openrewrite.java.Assertions.mavenProject;
import static org.openrewrite.maven.Assertions.pomXml;

class RemoveRedundantDependenciesTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RemoveRedundantDependencies("org.springframework.boot", "spring-boot-starter-*"));
    }

    @DocumentExample
    @Test
    void removeRedundantMavenDependency() {
        rewriteRun(
                spec -> spec.recipe(new RemoveRedundantDependencies(
                        "com.fasterxml.jackson.core", "jackson-databind")),
                mavenProject("my-app",
                        //language=xml
                        pomXml(
                                """
                                        <project>
                                          <modelVersion>4.0.0</modelVersion>
                                          <groupId>com.mycompany.app</groupId>
                                          <artifactId>my-app</artifactId>
                                          <version>1</version>
                                          <dependencies>
                                            <dependency>
                                              <groupId>com.fasterxml.jackson.core</groupId>
                                              <artifactId>jackson-databind</artifactId>
                                              <version>2.17.0</version>
                                            </dependency>
                                            <dependency>
                                              <groupId>com.fasterxml.jackson.core</groupId>
                                              <artifactId>jackson-core</artifactId>
                                              <version>2.17.0</version>
                                            </dependency>
                                          </dependencies>
                                        </project>
                                        """,
                                """
                                        <project>
                                          <modelVersion>4.0.0</modelVersion>
                                          <groupId>com.mycompany.app</groupId>
                                          <artifactId>my-app</artifactId>
                                          <version>1</version>
                                          <dependencies>
                                            <dependency>
                                              <groupId>com.fasterxml.jackson.core</groupId>
                                              <artifactId>jackson-databind</artifactId>
                                              <version>2.17.0</version>
                                            </dependency>
                                          </dependencies>
                                        </project>
                                        """
                        )
                )
        );
    }

    @Test
    void removeRedundantMavenDependencyInTestScope() {
        rewriteRun(
                spec -> spec.recipe(new RemoveRedundantDependencies(
                        "org.junit.jupiter", "junit-jupiter-engine")),
                mavenProject("my-app",
                        //language=xml
                        pomXml(
                                """
                                        <project>
                                          <modelVersion>4.0.0</modelVersion>
                                          <groupId>com.mycompany.app</groupId>
                                          <artifactId>my-app</artifactId>
                                          <version>1</version>
                                          <dependencies>
                                            <dependency>
                                              <groupId>org.junit.jupiter</groupId>
                                              <artifactId>junit-jupiter-engine</artifactId>
                                              <version>6.0.1</version>
                                              <scope>test</scope>
                                            </dependency>
                                            <dependency>
                                              <groupId>org.junit.jupiter</groupId>
                                              <artifactId>junit-jupiter-api</artifactId>
                                              <version>6.0.1</version>
                                              <scope>test</scope>
                                            </dependency>
                                          </dependencies>
                                        </project>
                                        """,
                                """
                                        <project>
                                          <modelVersion>4.0.0</modelVersion>
                                          <groupId>com.mycompany.app</groupId>
                                          <artifactId>my-app</artifactId>
                                          <version>1</version>
                                          <dependencies>
                                            <dependency>
                                              <groupId>org.junit.jupiter</groupId>
                                              <artifactId>junit-jupiter-engine</artifactId>
                                              <version>6.0.1</version>
                                              <scope>test</scope>
                                            </dependency>
                                          </dependencies>
                                        </project>
                                        """
                        )
                )
        );
    }

    @Test
    void removeMultipleRedundantDependencies() {
        rewriteRun(
                spec -> spec.recipe(new RemoveRedundantDependencies(
                        "com.fasterxml.jackson.core", "jackson-databind")),
                mavenProject("my-app",
                        //language=xml
                        pomXml(
                                """
                                        <project>
                                          <modelVersion>4.0.0</modelVersion>
                                          <groupId>com.mycompany.app</groupId>
                                          <artifactId>my-app</artifactId>
                                          <version>1</version>
                                          <dependencies>
                                            <dependency>
                                              <groupId>com.fasterxml.jackson.core</groupId>
                                              <artifactId>jackson-databind</artifactId>
                                              <version>2.17.0</version>
                                            </dependency>
                                            <dependency>
                                              <groupId>com.fasterxml.jackson.core</groupId>
                                              <artifactId>jackson-core</artifactId>
                                              <version>2.17.0</version>
                                            </dependency>
                                            <dependency>
                                              <groupId>com.fasterxml.jackson.core</groupId>
                                              <artifactId>jackson-annotations</artifactId>
                                              <version>2.17.0</version>
                                            </dependency>
                                          </dependencies>
                                        </project>
                                        """,
                                """
                                        <project>
                                          <modelVersion>4.0.0</modelVersion>
                                          <groupId>com.mycompany.app</groupId>
                                          <artifactId>my-app</artifactId>
                                          <version>1</version>
                                          <dependencies>
                                            <dependency>
                                              <groupId>com.fasterxml.jackson.core</groupId>
                                              <artifactId>jackson-databind</artifactId>
                                              <version>2.17.0</version>
                                            </dependency>
                                          </dependencies>
                                        </project>
                                        """
                        )
                )
        );
    }

    @Test
    void removesTomcatEmbedCoreWhenExclusionsMatchTransitive() {
        rewriteRun(
                //language=xml
                pomXml(
                        """
                                <project>
                                    <modelVersion>4.0.0</modelVersion>
                                    <groupId>com.sample</groupId>
                                    <artifactId>sample</artifactId>
                                    <version>1.0-SNAPSHOT</version>
                                    <parent>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-parent</artifactId>
                                      <version>3.2.3</version>
                                      <relativePath/>
                                    </parent>
                                    <dependencies>
                                      <dependency>
                                        <groupId>org.springframework.boot</groupId>
                                        <artifactId>spring-boot-starter-web</artifactId>
                                      </dependency>
                                      <dependency>
                                        <groupId>org.apache.tomcat.embed</groupId>
                                        <artifactId>tomcat-embed-core</artifactId>
                                        <exclusions>
                                          <exclusion>
                                            <groupId>org.apache.tomcat</groupId>
                                            <artifactId>tomcat-annotations-api</artifactId>
                                          </exclusion>
                                        </exclusions>
                                      </dependency>
                                    </dependencies>
                                </project>
                                """,
                        """
                                <project>
                                    <modelVersion>4.0.0</modelVersion>
                                    <groupId>com.sample</groupId>
                                    <artifactId>sample</artifactId>
                                    <version>1.0-SNAPSHOT</version>
                                    <parent>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-parent</artifactId>
                                      <version>3.2.3</version>
                                      <relativePath/>
                                    </parent>
                                    <dependencies>
                                      <dependency>
                                        <groupId>org.springframework.boot</groupId>
                                        <artifactId>spring-boot-starter-web</artifactId>
                                      </dependency>
                                    </dependencies>
                                </project>
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/8336")
    @Test
    void removesWebsocketWhenDirectRepeatsTheTransitiveExclusion() {
        // The mirror image: a direct websocket that repeats the same tomcat-annotations-api exclusion the
        // starter applies is truly equivalent to the transitively-provided one and should be removed.
        rewriteRun(
                spec -> spec.recipe(new RemoveRedundantDependencies(
                        "org.springframework.boot", "spring-boot-starter-web")),
                //language=xml
                pomXml(
                        """
                                <project>
                                    <modelVersion>4.0.0</modelVersion>
                                    <groupId>com.sample</groupId>
                                    <artifactId>sample</artifactId>
                                    <version>1.0-SNAPSHOT</version>
                                    <parent>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-parent</artifactId>
                                      <version>3.2.3</version>
                                      <relativePath/>
                                    </parent>
                                    <dependencies>
                                      <dependency>
                                        <groupId>org.springframework.boot</groupId>
                                        <artifactId>spring-boot-starter-web</artifactId>
                                      </dependency>
                                      <dependency>
                                        <groupId>org.apache.tomcat.embed</groupId>
                                        <artifactId>tomcat-embed-websocket</artifactId>
                                        <exclusions>
                                          <exclusion>
                                            <groupId>org.apache.tomcat</groupId>
                                            <artifactId>tomcat-annotations-api</artifactId>
                                          </exclusion>
                                        </exclusions>
                                      </dependency>
                                    </dependencies>
                                </project>
                                """,
                        """
                                <project>
                                    <modelVersion>4.0.0</modelVersion>
                                    <groupId>com.sample</groupId>
                                    <artifactId>sample</artifactId>
                                    <version>1.0-SNAPSHOT</version>
                                    <parent>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-parent</artifactId>
                                      <version>3.2.3</version>
                                      <relativePath/>
                                    </parent>
                                    <dependencies>
                                      <dependency>
                                        <groupId>org.springframework.boot</groupId>
                                        <artifactId>spring-boot-starter-web</artifactId>
                                      </dependency>
                                    </dependencies>
                                </project>
                                """
                )
        );
    }

    @Test
    void removeRedundantGradleDependency() {
        rewriteRun(
                spec -> spec.beforeRecipe(withToolingApi())
                        .recipe(new RemoveRedundantDependencies(
                                "com.fasterxml.jackson.core", "jackson-databind")),
                mavenProject("my-app",
                        //language=groovy
                        buildGradle(
                                """
                                        plugins {
                                            id 'java-library'
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation 'com.fasterxml.jackson.core:jackson-databind:2.17.0'
                                            implementation 'com.fasterxml.jackson.core:jackson-core:2.17.0'
                                        }
                                        """,
                                """
                                        plugins {
                                            id 'java-library'
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation 'com.fasterxml.jackson.core:jackson-databind:2.17.0'
                                        }
                                        """
                        )
                )
        );
    }

    @Test
    void removeRedundantGradleKotlinDslDependency() {
        rewriteRun(
                spec -> spec.beforeRecipe(withToolingApi())
                        .recipe(new RemoveRedundantDependencies(
                                "com.fasterxml.jackson.core", "jackson-databind")),
                mavenProject("my-app",
                        //language=kotlin
                        buildGradleKts(
                                """
                                        plugins {
                                            `java-library`
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation("com.fasterxml.jackson.core:jackson-databind:2.17.0")
                                            implementation("com.fasterxml.jackson.core:jackson-core:2.17.0")
                                        }
                                        """,
                                """
                                        plugins {
                                            `java-library`
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation("com.fasterxml.jackson.core:jackson-databind:2.17.0")
                                        }
                                        """
                        )
                )
        );
    }

    @Test
    void globGroupIdMatchesProvider() {
        rewriteRun(
                spec -> spec.recipe(new RemoveRedundantDependencies(
                        "com.fasterxml.jackson.*", "jackson-databind")),
                //language=xml
                pomXml(JACKSON_BEFORE, JACKSON_AFTER)
        );
    }

    @Test
    void singleCharacterWildcardMatchesProvider() {
        rewriteRun(
                spec -> spec.recipe(new RemoveRedundantDependencies(
                        "com.fasterxml.jackson.cor?", "jackson-databin?")),
                //language=xml
                pomXml(JACKSON_BEFORE, JACKSON_AFTER)
        );
    }

    @Test
    void wildcardArtifactIdRemovesDependenciesProvidedBySibling() {
        rewriteRun(
                spec -> spec.recipe(new RemoveRedundantDependencies(
                        "com.fasterxml.jackson.core", "*")),
                //language=xml
                pomXml(JACKSON_BEFORE, JACKSON_AFTER)
        );
    }

    @Test
    void matchAllWildcardsRemoveEveryTransitivelyProvidedDependency() {
        rewriteRun(
                spec -> spec.recipe(new RemoveRedundantDependencies("*", "*")),
                //language=xml
                pomXml(
                        """
                                <project>
                                  <modelVersion>4.0.0</modelVersion>
                                  <groupId>com.mycompany.app</groupId>
                                  <artifactId>my-app</artifactId>
                                  <version>1</version>
                                  <dependencies>
                                    <dependency>
                                      <groupId>com.fasterxml.jackson.core</groupId>
                                      <artifactId>jackson-databind</artifactId>
                                      <version>2.17.0</version>
                                    </dependency>
                                    <dependency>
                                      <groupId>com.fasterxml.jackson.core</groupId>
                                      <artifactId>jackson-core</artifactId>
                                      <version>2.17.0</version>
                                    </dependency>
                                    <dependency>
                                      <groupId>com.fasterxml.jackson.core</groupId>
                                      <artifactId>jackson-annotations</artifactId>
                                      <version>2.17.0</version>
                                    </dependency>
                                  </dependencies>
                                </project>
                                """,
                        """
                                <project>
                                  <modelVersion>4.0.0</modelVersion>
                                  <groupId>com.mycompany.app</groupId>
                                  <artifactId>my-app</artifactId>
                                  <version>1</version>
                                  <dependencies>
                                    <dependency>
                                      <groupId>com.fasterxml.jackson.core</groupId>
                                      <artifactId>jackson-databind</artifactId>
                                      <version>2.17.0</version>
                                    </dependency>
                                  </dependencies>
                                </project>
                                """
                )
        );
    }

    @Test
    void removesStarterMatchedByTheSameGlobAsItsProvider() {
        // spring-boot-starter-web transitively provides spring-boot-starter-json. Both match the
        // `spring-boot-starter-*` glob, so the redundant one must still be removed.
        rewriteRun(
                //language=xml
                pomXml(
                        """
                                <project>
                                    <modelVersion>4.0.0</modelVersion>
                                    <groupId>com.sample</groupId>
                                    <artifactId>sample</artifactId>
                                    <version>1.0-SNAPSHOT</version>
                                    <parent>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-parent</artifactId>
                                      <version>3.2.3</version>
                                      <relativePath/>
                                    </parent>
                                    <dependencies>
                                      <dependency>
                                        <groupId>org.springframework.boot</groupId>
                                        <artifactId>spring-boot-starter-web</artifactId>
                                      </dependency>
                                      <dependency>
                                        <groupId>org.springframework.boot</groupId>
                                        <artifactId>spring-boot-starter-json</artifactId>
                                      </dependency>
                                    </dependencies>
                                </project>
                                """,
                        """
                                <project>
                                    <modelVersion>4.0.0</modelVersion>
                                    <groupId>com.sample</groupId>
                                    <artifactId>sample</artifactId>
                                    <version>1.0-SNAPSHOT</version>
                                    <parent>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-parent</artifactId>
                                      <version>3.2.3</version>
                                      <relativePath/>
                                    </parent>
                                    <dependencies>
                                      <dependency>
                                        <groupId>org.springframework.boot</groupId>
                                        <artifactId>spring-boot-starter-web</artifactId>
                                      </dependency>
                                    </dependencies>
                                </project>
                                """
                )
        );
    }

    @Test
    void removeRedundantGradleDependencyWithWildcardArtifactId() {
        rewriteRun(
                spec -> spec.beforeRecipe(withToolingApi())
                        .recipe(new RemoveRedundantDependencies(
                                "com.fasterxml.jackson.core", "*")),
                mavenProject("my-app",
                        //language=groovy
                        buildGradle(
                                """
                                        plugins {
                                            id 'java-library'
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation 'com.fasterxml.jackson.core:jackson-databind:2.17.0'
                                            implementation 'com.fasterxml.jackson.core:jackson-core:2.17.0'
                                        }
                                        """,
                                """
                                        plugins {
                                            id 'java-library'
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation 'com.fasterxml.jackson.core:jackson-databind:2.17.0'
                                        }
                                        """
                        )
                )
        );
    }

    // spring-boot-starter brings snakeyaml at runtime, which is all a runtimeOnly declaration needs
    @Test
    void removeRuntimeOnlyGradleDependencyTheProviderBringsAtRuntime() {
        rewriteRun(
                spec -> spec.beforeRecipe(withToolingApi())
                        .recipe(new RemoveRedundantDependencies(
                                "org.springframework.boot", "spring-boot-starter-web")),
                mavenProject("my-app",
                        //language=groovy
                        buildGradle(
                                """
                                        plugins {
                                            id 'java-library'
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation 'org.springframework.boot:spring-boot-starter-web:2.0.3.RELEASE'
                                            runtimeOnly 'org.yaml:snakeyaml:1.19'
                                        }
                                        """,
                                """
                                        plugins {
                                            id 'java-library'
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation 'org.springframework.boot:spring-boot-starter-web:2.0.3.RELEASE'
                                        }
                                        """
                        )
                )
        );
    }

    // The starter asks for spring-web 5.0.7, so Gradle already selects that over the declared 5.0.1
    @Test
    void removeGradleDependencyDeclaredLowerThanTheProviderAsks() {
        rewriteRun(
                spec -> spec.beforeRecipe(withToolingApi())
                        .recipe(new RemoveRedundantDependencies(
                                "org.springframework.boot", "spring-boot-starter-web")),
                mavenProject("my-app",
                        //language=groovy
                        buildGradle(
                                """
                                        plugins {
                                            id 'java-library'
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation 'org.springframework.boot:spring-boot-starter-web:2.0.3.RELEASE'
                                            implementation 'org.springframework:spring-web:5.0.1.RELEASE'
                                        }
                                        """,
                                """
                                        plugins {
                                            id 'java-library'
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation 'org.springframework.boot:spring-boot-starter-web:2.0.3.RELEASE'
                                        }
                                        """
                        )
                )
        );
    }

    // The platform still manages spring-web once the declaration is gone
    @Test
    void removeVersionlessGradleDependencyManagedByAPlatform() {
        rewriteRun(
                spec -> spec.beforeRecipe(withToolingApi())
                        .recipe(new RemoveRedundantDependencies(
                                "org.springframework.boot", "spring-boot-starter-web")),
                mavenProject("my-app",
                        //language=groovy
                        buildGradle(
                                """
                                        plugins {
                                            id 'java-library'
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation platform('org.springframework.boot:spring-boot-dependencies:2.7.18')
                                            implementation 'org.springframework.boot:spring-boot-starter-web'
                                            implementation 'org.springframework:spring-web'
                                        }
                                        """,
                                """
                                        plugins {
                                            id 'java-library'
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation platform('org.springframework.boot:spring-boot-dependencies:2.7.18')
                                            implementation 'org.springframework.boot:spring-boot-starter-web'
                                        }
                                        """
                        )
                )
        );
    }

    // Gradle only excludes a module when every path to it does, and the starter's path to jackson-databind doesn't,
    // so the declaration's exclusion already has no effect
    @Test
    void removeGradleDependencyDeclaringExclusionsTheProviderPathIgnores() {
        rewriteRun(
                spec -> spec.beforeRecipe(withToolingApi())
                        .recipe(new RemoveRedundantDependencies(
                                "org.springframework.boot", "spring-boot-starter-json")),
                mavenProject("my-app",
                        //language=groovy
                        buildGradle(
                                """
                                        plugins {
                                            id 'java-library'
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation 'org.springframework.boot:spring-boot-starter-json:2.0.3.RELEASE'
                                            implementation('com.fasterxml.jackson.core:jackson-databind:2.9.6') {
                                                exclude group: 'com.fasterxml.jackson.core', module: 'jackson-annotations'
                                            }
                                        }
                                        """,
                                """
                                        plugins {
                                            id 'java-library'
                                        }
                                        repositories {
                                            mavenCentral()
                                        }
                                        dependencies {
                                            implementation 'org.springframework.boot:spring-boot-starter-json:2.0.3.RELEASE'
                                        }
                                        """
                        )
                )
        );
    }

    // From carlan/m220j: spring-boot-starter-security brings spring-context 5.0.8, so removal can only upgrade
    @Issue("https://github.com/openrewrite/rewrite-java-dependencies/issues/211")
    @Test
    void removesDependencyWhenAnotherDirectDependencyWouldMediateToAHigherVersion() {
        rewriteRun(
                spec -> spec.recipe(new RemoveRedundantDependencies(
                        "org.springframework.boot", "spring-boot-starter-web")),
                //language=xml
                pomXml(
                        """
                                <project>
                                  <modelVersion>4.0.0</modelVersion>
                                  <groupId>com.mycompany.app</groupId>
                                  <artifactId>my-app</artifactId>
                                  <version>1</version>
                                  <dependencies>
                                    <dependency>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-web</artifactId>
                                      <version>2.0.3.RELEASE</version>
                                    </dependency>
                                    <dependency>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-security</artifactId>
                                      <version>2.0.4.RELEASE</version>
                                    </dependency>
                                    <dependency>
                                      <groupId>org.springframework</groupId>
                                      <artifactId>spring-context</artifactId>
                                      <version>5.0.7.RELEASE</version>
                                    </dependency>
                                  </dependencies>
                                </project>
                                """,
                        """
                                <project>
                                  <modelVersion>4.0.0</modelVersion>
                                  <groupId>com.mycompany.app</groupId>
                                  <artifactId>my-app</artifactId>
                                  <version>1</version>
                                  <dependencies>
                                    <dependency>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-web</artifactId>
                                      <version>2.0.3.RELEASE</version>
                                    </dependency>
                                    <dependency>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-security</artifactId>
                                      <version>2.0.4.RELEASE</version>
                                    </dependency>
                                  </dependencies>
                                </project>
                                """
                )
        );
    }

    // As keepsDependencyWhenSiblingWithExclusionsWouldMediateToALowerVersion, but the imported BOM manages spring-web,
    // which also applies to the copy struts2-spring-plugin brings, so removal changes nothing
    @Test
    void removesDependencyWhenSiblingWouldMediateToALowerVersionButABomManagesIt() {
        rewriteRun(
                spec -> spec.recipe(new RemoveRedundantDependencies(
                        "org.springframework.boot", "spring-boot-starter-web")),
                //language=xml
                pomXml(
                        """
                                <project>
                                  <modelVersion>4.0.0</modelVersion>
                                  <groupId>com.mycompany.app</groupId>
                                  <artifactId>my-app</artifactId>
                                  <version>1</version>
                                  <dependencyManagement>
                                    <dependencies>
                                      <dependency>
                                        <groupId>org.springframework</groupId>
                                        <artifactId>spring-framework-bom</artifactId>
                                        <version>5.1.9.RELEASE</version>
                                        <type>pom</type>
                                        <scope>import</scope>
                                      </dependency>
                                    </dependencies>
                                  </dependencyManagement>
                                  <dependencies>
                                    <dependency>
                                      <groupId>org.apache.struts</groupId>
                                      <artifactId>struts2-spring-plugin</artifactId>
                                      <version>2.5.20</version>
                                    </dependency>
                                    <dependency>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-web</artifactId>
                                      <version>2.1.7.RELEASE</version>
                                    </dependency>
                                    <dependency>
                                      <groupId>org.springframework</groupId>
                                      <artifactId>spring-web</artifactId>
                                    </dependency>
                                  </dependencies>
                                </project>
                                """,
                        """
                                <project>
                                  <modelVersion>4.0.0</modelVersion>
                                  <groupId>com.mycompany.app</groupId>
                                  <artifactId>my-app</artifactId>
                                  <version>1</version>
                                  <dependencyManagement>
                                    <dependencies>
                                      <dependency>
                                        <groupId>org.springframework</groupId>
                                        <artifactId>spring-framework-bom</artifactId>
                                        <version>5.1.9.RELEASE</version>
                                        <type>pom</type>
                                        <scope>import</scope>
                                      </dependency>
                                    </dependencies>
                                  </dependencyManagement>
                                  <dependencies>
                                    <dependency>
                                      <groupId>org.apache.struts</groupId>
                                      <artifactId>struts2-spring-plugin</artifactId>
                                      <version>2.5.20</version>
                                    </dependency>
                                    <dependency>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-web</artifactId>
                                      <version>2.1.7.RELEASE</version>
                                    </dependency>
                                  </dependencies>
                                </project>
                                """
                )
        );
    }

    // As keepsDependencyWhenSiblingWithExclusionsWouldMediateToALowerVersion, but the imported BOM manages spring-web
    // at a newer version, so removal is an upgrade whatever struts2-spring-plugin brings
    @Test
    void removesDependencyWhenABomManagesAHigherVersion() {
        rewriteRun(
                spec -> spec.recipe(new RemoveRedundantDependencies(
                        "org.springframework.boot", "spring-boot-starter-web")),
                //language=xml
                pomXml(
                        """
                                <project>
                                  <modelVersion>4.0.0</modelVersion>
                                  <groupId>com.mycompany.app</groupId>
                                  <artifactId>my-app</artifactId>
                                  <version>1</version>
                                  <dependencyManagement>
                                    <dependencies>
                                      <dependency>
                                        <groupId>org.springframework</groupId>
                                        <artifactId>spring-framework-bom</artifactId>
                                        <version>5.1.10.RELEASE</version>
                                        <type>pom</type>
                                        <scope>import</scope>
                                      </dependency>
                                    </dependencies>
                                  </dependencyManagement>
                                  <dependencies>
                                    <dependency>
                                      <groupId>org.apache.struts</groupId>
                                      <artifactId>struts2-spring-plugin</artifactId>
                                      <version>2.5.20</version>
                                    </dependency>
                                    <dependency>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-web</artifactId>
                                      <version>2.1.7.RELEASE</version>
                                    </dependency>
                                    <dependency>
                                      <groupId>org.springframework</groupId>
                                      <artifactId>spring-web</artifactId>
                                      <version>5.1.9.RELEASE</version>
                                    </dependency>
                                  </dependencies>
                                </project>
                                """,
                        """
                                <project>
                                  <modelVersion>4.0.0</modelVersion>
                                  <groupId>com.mycompany.app</groupId>
                                  <artifactId>my-app</artifactId>
                                  <version>1</version>
                                  <dependencyManagement>
                                    <dependencies>
                                      <dependency>
                                        <groupId>org.springframework</groupId>
                                        <artifactId>spring-framework-bom</artifactId>
                                        <version>5.1.10.RELEASE</version>
                                        <type>pom</type>
                                        <scope>import</scope>
                                      </dependency>
                                    </dependencies>
                                  </dependencyManagement>
                                  <dependencies>
                                    <dependency>
                                      <groupId>org.apache.struts</groupId>
                                      <artifactId>struts2-spring-plugin</artifactId>
                                      <version>2.5.20</version>
                                    </dependency>
                                    <dependency>
                                      <groupId>org.springframework.boot</groupId>
                                      <artifactId>spring-boot-starter-web</artifactId>
                                      <version>2.1.7.RELEASE</version>
                                    </dependency>
                                  </dependencies>
                                </project>
                                """
                )
        );
    }

    private static final String JACKSON_BEFORE = """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <groupId>com.mycompany.app</groupId>
              <artifactId>my-app</artifactId>
              <version>1</version>
              <dependencies>
                <dependency>
                  <groupId>com.fasterxml.jackson.core</groupId>
                  <artifactId>jackson-databind</artifactId>
                  <version>2.17.0</version>
                </dependency>
                <dependency>
                  <groupId>com.fasterxml.jackson.core</groupId>
                  <artifactId>jackson-core</artifactId>
                  <version>2.17.0</version>
                </dependency>
              </dependencies>
            </project>
            """;

    private static final String JACKSON_AFTER = """
            <project>
              <modelVersion>4.0.0</modelVersion>
              <groupId>com.mycompany.app</groupId>
              <artifactId>my-app</artifactId>
              <version>1</version>
              <dependencies>
                <dependency>
                  <groupId>com.fasterxml.jackson.core</groupId>
                  <artifactId>jackson-databind</artifactId>
                  <version>2.17.0</version>
                </dependency>
              </dependencies>
            </project>
            """;

    @Nested
    class NoChange {
        @Test
        void doNotRemoveWhenVersionsDiffer() {
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies(
                            "com.fasterxml.jackson.core", "jackson-databind")),
                    mavenProject("my-app",
                            //language=xml
                            pomXml(
                                    """
                                            <project>
                                              <modelVersion>4.0.0</modelVersion>
                                              <groupId>com.mycompany.app</groupId>
                                              <artifactId>my-app</artifactId>
                                              <version>1</version>
                                              <dependencies>
                                                <dependency>
                                                  <groupId>com.fasterxml.jackson.core</groupId>
                                                  <artifactId>jackson-databind</artifactId>
                                                  <version>2.17.0</version>
                                                </dependency>
                                                <dependency>
                                                  <groupId>com.fasterxml.jackson.core</groupId>
                                                  <artifactId>jackson-core</artifactId>
                                                  <version>2.16.0</version>
                                                </dependency>
                                              </dependencies>
                                            </project>
                                            """
                            )
                    )
            );
        }

        @Test
        void doNotRemoveWhenExcluded() {
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies(
                            "com.fasterxml.jackson.core", "jackson-databind")),
                    mavenProject("my-app",
                            //language=xml
                            pomXml(
                                    """
                                            <project>
                                              <modelVersion>4.0.0</modelVersion>
                                              <groupId>com.mycompany.app</groupId>
                                              <artifactId>my-app</artifactId>
                                              <version>1</version>
                                              <dependencies>
                                                <dependency>
                                                  <groupId>com.fasterxml.jackson.core</groupId>
                                                  <artifactId>jackson-databind</artifactId>
                                                  <version>2.17.0</version>
                                                  <exclusions>
                                                    <exclusion>
                                                      <groupId>com.fasterxml.jackson.core</groupId>
                                                      <artifactId>jackson-core</artifactId>
                                                    </exclusion>
                                                  </exclusions>
                                                </dependency>
                                                <dependency>
                                                  <groupId>com.fasterxml.jackson.core</groupId>
                                                  <artifactId>jackson-core</artifactId>
                                                  <version>2.17.0</version>
                                                </dependency>
                                              </dependencies>
                                            </project>
                                            """
                            )
                    )
            );
        }

        @Test
        void doNotRemoveDirectDependencyItself() {
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies(
                            "com.fasterxml.jackson.core", "jackson-databind")),
                    mavenProject("my-app",
                            //language=xml
                            pomXml(
                                    """
                                            <project>
                                              <modelVersion>4.0.0</modelVersion>
                                              <groupId>com.mycompany.app</groupId>
                                              <artifactId>my-app</artifactId>
                                              <version>1</version>
                                              <dependencies>
                                                <dependency>
                                                  <groupId>com.fasterxml.jackson.core</groupId>
                                                  <artifactId>jackson-databind</artifactId>
                                                  <version>2.17.0</version>
                                                </dependency>
                                              </dependencies>
                                            </project>
                                            """
                            )
                    )
            );
        }

        @Test
        void noMatchingParentDependency() {
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies(
                            "org.nonexistent", "nonexistent")),
                    mavenProject("my-app",
                            //language=xml
                            pomXml(
                                    """
                                            <project>
                                              <modelVersion>4.0.0</modelVersion>
                                              <groupId>com.mycompany.app</groupId>
                                              <artifactId>my-app</artifactId>
                                              <version>1</version>
                                              <dependencies>
                                                <dependency>
                                                  <groupId>com.fasterxml.jackson.core</groupId>
                                                  <artifactId>jackson-databind</artifactId>
                                                  <version>2.17.0</version>
                                                </dependency>
                                                <dependency>
                                                  <groupId>com.fasterxml.jackson.core</groupId>
                                                  <artifactId>jackson-core</artifactId>
                                                  <version>2.17.0</version>
                                                </dependency>
                                              </dependencies>
                                            </project>
                                            """
                            )
                    )
            );
        }

        @Test
        void keepsTomcatEmbedCoreWhenExclusionsDiffer() {
            rewriteRun(
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                        <modelVersion>4.0.0</modelVersion>
                                        <groupId>com.sample</groupId>
                                        <artifactId>sample</artifactId>
                                        <version>1.0-SNAPSHOT</version>
                                        <parent>
                                          <groupId>org.springframework.boot</groupId>
                                          <artifactId>spring-boot-starter-parent</artifactId>
                                          <version>3.2.3</version>
                                          <relativePath/>
                                        </parent>
                                        <dependencies>
                                          <dependency>
                                            <groupId>org.springframework.boot</groupId>
                                            <artifactId>spring-boot-starter-web</artifactId>
                                          </dependency>
                                          <dependency>
                                            <groupId>org.apache.tomcat.embed</groupId>
                                            <artifactId>tomcat-embed-core</artifactId>
                                            <exclusions>
                                              <exclusion>
                                                <groupId>org.apache.tomcat</groupId>
                                                <artifactId>tomcat-embed-programmatic</artifactId>
                                              </exclusion>
                                            </exclusions>
                                          </dependency>
                                        </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        @Test
        void keepsTomcatEmbedCoreWhenDirectHasNoExclusions() {
            rewriteRun(
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                        <modelVersion>4.0.0</modelVersion>
                                        <groupId>com.sample</groupId>
                                        <artifactId>sample</artifactId>
                                        <version>1.0-SNAPSHOT</version>
                                        <parent>
                                          <groupId>org.springframework.boot</groupId>
                                          <artifactId>spring-boot-starter-parent</artifactId>
                                          <version>3.2.3</version>
                                          <relativePath/>
                                        </parent>
                                        <dependencies>
                                          <dependency>
                                            <groupId>org.springframework.boot</groupId>
                                            <artifactId>spring-boot-starter-web</artifactId>
                                          </dependency>
                                          <dependency>
                                            <groupId>org.apache.tomcat.embed</groupId>
                                            <artifactId>tomcat-embed-core</artifactId>
                                          </dependency>
                                        </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        @Test
        void keepsDirectCompileJunitJupiterWhenTransitiveIsTestScoped() {
            rewriteRun(
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                        <modelVersion>4.0.0</modelVersion>
                                        <groupId>com.sample</groupId>
                                        <artifactId>sample</artifactId>
                                        <version>1.0-SNAPSHOT</version>
                                        <parent>
                                          <groupId>org.springframework.boot</groupId>
                                          <artifactId>spring-boot-starter-parent</artifactId>
                                          <version>3.2.3</version>
                                          <relativePath/>
                                        </parent>
                                        <dependencies>
                                          <dependency>
                                            <groupId>org.junit.jupiter</groupId>
                                            <artifactId>junit-jupiter</artifactId>
                                          </dependency>
                                          <dependency>
                                            <groupId>org.springframework.boot</groupId>
                                            <artifactId>spring-boot-starter-test</artifactId>
                                            <scope>test</scope>
                                          </dependency>
                                        </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        @Test
        void keepsRuntimeTomcatEmbedCoreWhenTransitiveIsCompileScoped() {
            rewriteRun(
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                        <modelVersion>4.0.0</modelVersion>
                                        <groupId>com.sample</groupId>
                                        <artifactId>sample</artifactId>
                                        <version>1.0-SNAPSHOT</version>
                                        <parent>
                                          <groupId>org.springframework.boot</groupId>
                                          <artifactId>spring-boot-starter-parent</artifactId>
                                          <version>3.2.3</version>
                                          <relativePath/>
                                        </parent>
                                        <dependencies>
                                          <dependency>
                                            <groupId>org.springframework.boot</groupId>
                                            <artifactId>spring-boot-starter-web</artifactId>
                                          </dependency>
                                          <dependency>
                                            <groupId>org.apache.tomcat.embed</groupId>
                                            <artifactId>tomcat-embed-core</artifactId>
                                            <scope>runtime</scope>
                                          </dependency>
                                        </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        @Test
        void keepsDirectCompileTomcatEmbedCoreWhenProviderIsProvidedScoped() {
            rewriteRun(
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                        <modelVersion>4.0.0</modelVersion>
                                        <groupId>com.sample</groupId>
                                        <artifactId>sample</artifactId>
                                        <version>1.0-SNAPSHOT</version>
                                        <parent>
                                          <groupId>org.springframework.boot</groupId>
                                          <artifactId>spring-boot-starter-parent</artifactId>
                                          <version>3.2.3</version>
                                          <relativePath/>
                                        </parent>
                                        <dependencies>
                                          <dependency>
                                            <groupId>org.springframework.boot</groupId>
                                            <artifactId>spring-boot-starter-web</artifactId>
                                            <scope>provided</scope>
                                          </dependency>
                                          <dependency>
                                            <groupId>org.apache.tomcat.embed</groupId>
                                            <artifactId>tomcat-embed-core</artifactId>
                                          </dependency>
                                        </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        @Test
        void keepsJakartaClientWhenTransitiveInheritsUnrelatedExclusions() {
            // Known conservative limitation: resolution propagates ancestor exclusions into each transitive's
            // requested dependency, so the transitive jakarta.ws.rs-api carries an inherited jakarta.activation-api
            // exclusion it could never have honoured, while the direct declaration carries none. Removing this
            // would in fact be safe, but telling that apart requires resolving the coordinate's own closure, so
            // the recipe keeps the dependency rather than risk an unsafe removal.
            rewriteRun(
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                        <modelVersion>4.0.0</modelVersion>
                                        <groupId>com.sample</groupId>
                                        <artifactId>sample</artifactId>
                                        <version>1.0-SNAPSHOT</version>
                                        <parent>
                                          <groupId>org.springframework.boot</groupId>
                                          <artifactId>spring-boot-starter-parent</artifactId>
                                          <version>3.2.3</version>
                                          <relativePath/>
                                        </parent>
                                        <dependencies>
                                          <dependency>
                                            <groupId>org.springframework.boot</groupId>
                                            <artifactId>spring-boot-starter-jersey</artifactId>
                                          </dependency>
                                          <dependency>
                                            <groupId>jakarta.ws.rs</groupId>
                                            <artifactId>jakarta.ws.rs-api</artifactId>
                                            <version>3.1.0</version>
                                          </dependency>
                                        </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        @Test
        void keepsJerseyClientWhenDirectExclusionsDifferFromTransitive() {
            rewriteRun(
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                        <modelVersion>4.0.0</modelVersion>
                                        <groupId>com.sample</groupId>
                                        <artifactId>sample</artifactId>
                                        <version>1.0-SNAPSHOT</version>
                                        <parent>
                                          <groupId>org.springframework.boot</groupId>
                                          <artifactId>spring-boot-starter-parent</artifactId>
                                          <version>3.2.3</version>
                                          <relativePath/>
                                        </parent>
                                        <dependencies>
                                          <dependency>
                                            <groupId>org.springframework.boot</groupId>
                                            <artifactId>spring-boot-starter-jersey</artifactId>
                                          </dependency>
                                          <dependency>
                                            <groupId>org.glassfish.jersey.core</groupId>
                                            <artifactId>jersey-client</artifactId>
                                            <version>3.1.5</version>
                                            <exclusions>
                                              <exclusion>
                                                <groupId>jakarta.inject</groupId>
                                                <artifactId>jakarta.inject-api</artifactId>
                                              </exclusion>
                                            </exclusions>
                                          </dependency>
                                        </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/8336")
        @Test
        void keepsWebsocketWhenDirectHasNoExclusionButTransitiveDoes() {
            // spring-boot-starter-tomcat excludes tomcat-annotations-api from tomcat-embed-websocket, which still
            // brings its own tomcat-embed-core. A direct websocket with no exclusion is therefore NOT equivalent to
            // the transitively-provided one and must be kept, even though websocket's effective-exclusion set is
            // emptied by mediation (annotations-api is pruned at the shared embed-core node first).
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies(
                            "org.springframework.boot", "spring-boot-starter-web")),
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                        <modelVersion>4.0.0</modelVersion>
                                        <groupId>com.sample</groupId>
                                        <artifactId>sample</artifactId>
                                        <version>1.0-SNAPSHOT</version>
                                        <parent>
                                          <groupId>org.springframework.boot</groupId>
                                          <artifactId>spring-boot-starter-parent</artifactId>
                                          <version>3.2.3</version>
                                          <relativePath/>
                                        </parent>
                                        <dependencies>
                                          <dependency>
                                            <groupId>org.springframework.boot</groupId>
                                            <artifactId>spring-boot-starter-web</artifactId>
                                          </dependency>
                                          <dependency>
                                            <groupId>org.apache.tomcat.embed</groupId>
                                            <artifactId>tomcat-embed-websocket</artifactId>
                                          </dependency>
                                        </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveGradleDependencyDeclaringVersionConstraint() {
            rewriteRun(
                    spec -> spec.beforeRecipe(withToolingApi())
                            .recipe(new RemoveRedundantDependencies(
                                    "com.fasterxml.jackson.core", "jackson-databind")),
                    mavenProject("my-app",
                            //language=groovy
                            buildGradle(
                                    """
                                            plugins {
                                                id 'java-library'
                                            }
                                            repositories {
                                                mavenCentral()
                                            }
                                            dependencies {
                                                implementation 'com.fasterxml.jackson.core:jackson-databind:2.17.0'
                                                implementation('com.fasterxml.jackson.core:jackson-core') {
                                                    version {
                                                        prefer '2.17.0'
                                                        strictly '[2.17.0,2.18.0)'
                                                    }
                                                }
                                            }
                                            """
                            )
                    )
            );
        }

        // spring-boot-starter only brings snakeyaml at runtime, so removing it would drop it from compileClasspath
        @Test
        void keepsCompileGradleDependencyTheProviderOnlyBringsAtRuntime() {
            rewriteRun(
                    spec -> spec.beforeRecipe(withToolingApi())
                            .recipe(new RemoveRedundantDependencies(
                                    "org.springframework.boot", "spring-boot-starter-web")),
                    mavenProject("my-app",
                            //language=groovy
                            buildGradle(
                                    """
                                            plugins {
                                                id 'java-library'
                                            }
                                            repositories {
                                                mavenCentral()
                                            }
                                            dependencies {
                                                implementation 'org.springframework.boot:spring-boot-starter-web:2.0.3.RELEASE'
                                                implementation 'org.yaml:snakeyaml:1.19'
                                            }
                                            """
                            )
                    )
            );
        }

        // jackson-databind excludes jackson-core, so the declaration is the only thing that brings it
        @Test
        void keepsGradleDependencyTheProviderExcludes() {
            rewriteRun(
                    spec -> spec.beforeRecipe(withToolingApi())
                            .recipe(new RemoveRedundantDependencies(
                                    "com.fasterxml.jackson.core", "jackson-databind")),
                    mavenProject("my-app",
                            //language=groovy
                            buildGradle(
                                    """
                                            plugins {
                                                id 'java-library'
                                            }
                                            repositories {
                                                mavenCentral()
                                            }
                                            dependencies {
                                                implementation 'com.fasterxml.jackson.core:jackson-core:2.11.0'
                                                implementation('com.fasterxml.jackson.core:jackson-databind:2.11.0') {
                                                    exclude group: 'com.fasterxml.jackson.core', module: 'jackson-core'
                                                }
                                            }
                                            """
                            )
                    )
            );
        }

        // The starter asks for spring-web 5.0.7, so without the declaration Gradle would select the lower version
        @Test
        void keepsGradleDependencyDeclaredHigherThanTheProviderAsks() {
            rewriteRun(
                    spec -> spec.beforeRecipe(withToolingApi())
                            .recipe(new RemoveRedundantDependencies(
                                    "org.springframework.boot", "spring-boot-starter-web")),
                    mavenProject("my-app",
                            //language=groovy
                            buildGradle(
                                    """
                                            plugins {
                                                id 'java-library'
                                            }
                                            repositories {
                                                mavenCentral()
                                            }
                                            dependencies {
                                                implementation 'org.springframework.boot:spring-boot-starter-web:2.0.3.RELEASE'
                                                implementation 'org.springframework:spring-web:5.0.9.RELEASE'
                                            }
                                            """
                            )
                    )
            );
        }

        // The provider is only on the test classpaths, so nothing else brings spring-web to compileClasspath
        @Test
        void keepsGradleDependencyWhenTheProviderIsOnlyATestDependency() {
            rewriteRun(
                    spec -> spec.beforeRecipe(withToolingApi())
                            .recipe(new RemoveRedundantDependencies(
                                    "org.springframework.boot", "spring-boot-starter-web")),
                    mavenProject("my-app",
                            //language=groovy
                            buildGradle(
                                    """
                                            plugins {
                                                id 'java-library'
                                            }
                                            repositories {
                                                mavenCentral()
                                            }
                                            dependencies {
                                                testImplementation 'org.springframework.boot:spring-boot-starter-web:2.7.18'
                                                implementation 'org.springframework:spring-web:5.3.31'
                                            }
                                            """
                            )
                    )
            );
        }

        @Test
        void matchAllWildcardsKeepDependenciesNobodyElseProvides() {
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies("*", "*")),
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                      <modelVersion>4.0.0</modelVersion>
                                      <groupId>com.mycompany.app</groupId>
                                      <artifactId>my-app</artifactId>
                                      <version>1</version>
                                      <dependencies>
                                        <dependency>
                                          <groupId>com.fasterxml.jackson.core</groupId>
                                          <artifactId>jackson-databind</artifactId>
                                          <version>2.17.0</version>
                                        </dependency>
                                        <dependency>
                                          <groupId>org.apache.commons</groupId>
                                          <artifactId>commons-lang3</artifactId>
                                          <version>3.14.0</version>
                                        </dependency>
                                      </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-java-dependencies/issues/211")
        @Test
        void keepsDependencyThatIsOptionalInProvider() {
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies(
                            "org.apache.commons", "commons-compress")),
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                      <modelVersion>4.0.0</modelVersion>
                                      <groupId>com.mycompany.app</groupId>
                                      <artifactId>my-app</artifactId>
                                      <version>1</version>
                                      <dependencies>
                                        <dependency>
                                          <groupId>org.apache.commons</groupId>
                                          <artifactId>commons-compress</artifactId>
                                          <version>1.26.0</version>
                                        </dependency>
                                        <dependency>
                                          <groupId>org.tukaani</groupId>
                                          <artifactId>xz</artifactId>
                                          <version>1.9</version>
                                        </dependency>
                                      </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        // From parameswaranvv/struts-springboot-migration: struts2-spring-plugin brings spring-web 4.3.20 nearer,
        // so the explicit 5.1.9 declaration is what prevents a downgrade
        @Issue("https://github.com/openrewrite/rewrite-java-dependencies/issues/211")
        @Test
        void keepsDependencyWhenSiblingWithExclusionsWouldMediateToALowerVersion() {
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies(
                            "org.springframework.boot", "spring-boot-starter-web")),
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                      <modelVersion>4.0.0</modelVersion>
                                      <groupId>com.mycompany.app</groupId>
                                      <artifactId>my-app</artifactId>
                                      <version>1</version>
                                      <dependencies>
                                        <dependency>
                                          <groupId>org.apache.struts</groupId>
                                          <artifactId>struts2-spring-plugin</artifactId>
                                          <version>2.5.20</version>
                                          <exclusions>
                                            <exclusion>
                                              <groupId>org.springframework</groupId>
                                              <artifactId>spring-core</artifactId>
                                            </exclusion>
                                            <exclusion>
                                              <groupId>org.springframework</groupId>
                                              <artifactId>spring-beans</artifactId>
                                            </exclusion>
                                            <exclusion>
                                              <groupId>org.springframework</groupId>
                                              <artifactId>spring-context</artifactId>
                                            </exclusion>
                                          </exclusions>
                                        </dependency>
                                        <dependency>
                                          <groupId>org.springframework.boot</groupId>
                                          <artifactId>spring-boot-starter-web</artifactId>
                                          <version>2.1.7.RELEASE</version>
                                        </dependency>
                                        <dependency>
                                          <groupId>org.springframework</groupId>
                                          <artifactId>spring-web</artifactId>
                                          <version>5.1.9.RELEASE</version>
                                        </dependency>
                                      </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        // From ax1sX/SpringSecurity: spring-boot-starter only brings snakeyaml at runtime scope
        @Issue("https://github.com/openrewrite/rewrite-java-dependencies/issues/211")
        @Test
        void keepsCompileDependencyWhenProviderOnlySuppliesItAtRuntime() {
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies(
                            "org.springframework.boot", "spring-boot-starter-web")),
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                      <modelVersion>4.0.0</modelVersion>
                                      <groupId>com.mycompany.app</groupId>
                                      <artifactId>my-app</artifactId>
                                      <version>1</version>
                                      <dependencies>
                                        <dependency>
                                          <groupId>org.springframework.boot</groupId>
                                          <artifactId>spring-boot-starter-web</artifactId>
                                          <version>2.0.3.RELEASE</version>
                                        </dependency>
                                        <dependency>
                                          <groupId>org.yaml</groupId>
                                          <artifactId>snakeyaml</artifactId>
                                          <version>1.19</version>
                                        </dependency>
                                      </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        // Found validating against shijingsh/xiushang-knife4j: jackson-databind excludes jackson-core, and the
        // explicit jackson-core declaration is the only thing that supplies it. In that project the LST carried no
        // effective exclusions for the provider, which this test harness does not reproduce, so the test passes
        // without the fix too and only guards the behaviour.
        @Issue("https://github.com/openrewrite/rewrite-java-dependencies/issues/211")
        @Test
        void keepsDependencyThatTheProviderItselfExcludes() {
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies(
                            "com.fasterxml.jackson.core", "jackson-databind")),
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                      <modelVersion>4.0.0</modelVersion>
                                      <groupId>com.mycompany.app</groupId>
                                      <artifactId>my-app</artifactId>
                                      <version>1</version>
                                      <properties>
                                        <jackson.version>2.11.0</jackson.version>
                                      </properties>
                                      <dependencies>
                                        <dependency>
                                          <groupId>com.fasterxml.jackson.dataformat</groupId>
                                          <artifactId>jackson-dataformat-yaml</artifactId>
                                          <version>${jackson.version}</version>
                                        </dependency>
                                        <dependency>
                                          <groupId>com.fasterxml.jackson.core</groupId>
                                          <artifactId>jackson-core</artifactId>
                                          <version>${jackson.version}</version>
                                          <scope>compile</scope>
                                        </dependency>
                                        <dependency>
                                          <groupId>com.fasterxml.jackson.core</groupId>
                                          <artifactId>jackson-databind</artifactId>
                                          <version>${jackson.version}</version>
                                          <scope>compile</scope>
                                          <exclusions>
                                            <exclusion>
                                              <groupId>com.fasterxml.jackson.core</groupId>
                                              <artifactId>jackson-core</artifactId>
                                            </exclusion>
                                          </exclusions>
                                        </dependency>
                                      </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-java-dependencies/issues/211")
        @Test
        void keepsDependencyWithClassifier() {
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies(
                            "com.fasterxml.jackson.core", "jackson-databind")),
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                      <modelVersion>4.0.0</modelVersion>
                                      <groupId>com.mycompany.app</groupId>
                                      <artifactId>my-app</artifactId>
                                      <version>1</version>
                                      <dependencies>
                                        <dependency>
                                          <groupId>com.fasterxml.jackson.core</groupId>
                                          <artifactId>jackson-databind</artifactId>
                                          <version>2.17.0</version>
                                        </dependency>
                                        <dependency>
                                          <groupId>com.fasterxml.jackson.core</groupId>
                                          <artifactId>jackson-core</artifactId>
                                          <version>2.17.0</version>
                                          <classifier>sources</classifier>
                                        </dependency>
                                      </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-java-dependencies/issues/211")
        @Test
        void keepsPlainDependencyDeclaredAlongsideTestJar() {
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies(
                            "com.fasterxml.jackson.core", "jackson-databind")),
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                      <modelVersion>4.0.0</modelVersion>
                                      <groupId>com.mycompany.app</groupId>
                                      <artifactId>my-app</artifactId>
                                      <version>1</version>
                                      <dependencies>
                                        <dependency>
                                          <groupId>com.fasterxml.jackson.core</groupId>
                                          <artifactId>jackson-databind</artifactId>
                                          <version>2.17.0</version>
                                        </dependency>
                                        <dependency>
                                          <groupId>com.fasterxml.jackson.core</groupId>
                                          <artifactId>jackson-core</artifactId>
                                          <version>2.17.0</version>
                                        </dependency>
                                        <dependency>
                                          <groupId>com.fasterxml.jackson.core</groupId>
                                          <artifactId>jackson-core</artifactId>
                                          <version>2.17.0</version>
                                          <type>test-jar</type>
                                          <scope>test</scope>
                                        </dependency>
                                      </dependencies>
                                    </project>
                                    """
                    )
            );
        }

        // The explicit version overrides the imported BOM, which also applies to the copy the provider brings, so removing
        // the declaration would drop spring-web from 5.1.9 to the managed 5.0.8, even though no sibling brings an older one
        @Test
        void keepsDependencyWhenABomManagesALowerVersion() {
            rewriteRun(
                    spec -> spec.recipe(new RemoveRedundantDependencies(
                            "org.springframework.boot", "spring-boot-starter-web")),
                    //language=xml
                    pomXml(
                            """
                                    <project>
                                      <modelVersion>4.0.0</modelVersion>
                                      <groupId>com.mycompany.app</groupId>
                                      <artifactId>my-app</artifactId>
                                      <version>1</version>
                                      <dependencyManagement>
                                        <dependencies>
                                          <dependency>
                                            <groupId>org.springframework</groupId>
                                            <artifactId>spring-framework-bom</artifactId>
                                            <version>5.0.8.RELEASE</version>
                                            <type>pom</type>
                                            <scope>import</scope>
                                          </dependency>
                                        </dependencies>
                                      </dependencyManagement>
                                      <dependencies>
                                        <dependency>
                                          <groupId>org.springframework.boot</groupId>
                                          <artifactId>spring-boot-starter-web</artifactId>
                                          <version>2.1.7.RELEASE</version>
                                        </dependency>
                                        <dependency>
                                          <groupId>org.springframework</groupId>
                                          <artifactId>spring-web</artifactId>
                                          <version>5.1.9.RELEASE</version>
                                        </dependency>
                                      </dependencies>
                                    </project>
                                    """
                    )
            );
        }
    }

    @Test
    void instanceNameShowsTheProvidingDependency() {
        var recipe = new RemoveRedundantDependencies("org.springframework.boot", "spring-boot-starter*");
        assertThat(recipe.getInstanceName()).isEqualTo(recipe.getDisplayName() + " `org.springframework.boot:spring-boot-starter*`");
    }

    @Test
    void instanceNameOmitsTheSuffixWhenUnconfigured() {
        var recipe = new RemoveRedundantDependencies(null, null);
        assertThat(recipe.getInstanceName()).isEqualTo(recipe.getDisplayName());
    }
}
