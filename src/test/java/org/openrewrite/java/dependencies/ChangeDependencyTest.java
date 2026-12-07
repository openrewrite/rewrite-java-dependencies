/*
 * Copyright 2023 the original author or authors.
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
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.config.DataTableDescriptor;
import org.openrewrite.maven.table.MavenMetadataFailures;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openrewrite.gradle.Assertions.buildGradle;
import static org.openrewrite.gradle.Assertions.buildGradleKts;
import static org.openrewrite.gradle.toolingapi.Assertions.withToolingApi;
import static org.openrewrite.java.Assertions.mavenProject;
import static org.openrewrite.maven.Assertions.pomXml;

class ChangeDependencyTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new ChangeDependency("commons-lang", "commons-lang", "org.apache.commons", "commons-lang3", "3.11.x", null, null, null));
    }

    @DocumentExample("Change Gradle dependency")
    @Test
    void changeGradleDependency() {
        rewriteRun(
          spec -> spec.beforeRecipe(withToolingApi()),
          //language=groovy
          buildGradle(
            """
              plugins {
                  id "java-library"
              }

              repositories {
                  mavenCentral()
              }

              dependencies {
                  implementation "commons-lang:commons-lang:2.6"
              }
              """,
            """
              plugins {
                  id "java-library"
              }

              repositories {
                  mavenCentral()
              }

              dependencies {
                  implementation "org.apache.commons:commons-lang3:3.11"
              }
              """
          )
        );
    }

    @Test
    void changeGradleKotlinDslDependency() {
        rewriteRun(
          spec -> spec.beforeRecipe(withToolingApi()),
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
                  implementation("commons-lang:commons-lang:2.6")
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
                  implementation("org.apache.commons:commons-lang3:3.11")
              }
              """
          )
        );
    }

    @Test
    void changeMavenDependency() {
        rewriteRun(
          //language=xml
          pomXml(
            """
              <project>
                  <groupId>com.example.app</groupId>
                  <artifactId>my-app</artifactId>
                  <version>1</version>
                  <dependencies>
                      <dependency>
                          <groupId>commons-lang</groupId>
                          <artifactId>commons-lang</artifactId>
                          <version>2.6</version>
                      </dependency>
                  </dependencies>
              </project>
              """,
            """
              <project>
                  <groupId>com.example.app</groupId>
                  <artifactId>my-app</artifactId>
                  <version>1</version>
                  <dependencies>
                      <dependency>
                          <groupId>org.apache.commons</groupId>
                          <artifactId>commons-lang3</artifactId>
                          <version>3.11</version>
                      </dependency>
                  </dependencies>
              </project>
              """
          )
        );
    }

    @Test
    void changeMavenDependencyToAlreadyPresent() {
        rewriteRun(
          //language=xml
          pomXml(
            """
              <project>
                  <groupId>com.example.app</groupId>
                  <artifactId>my-app</artifactId>
                  <version>1</version>
                  <dependencies>
                      <dependency>
                          <groupId>org.apache.commons</groupId>
                          <artifactId>commons-lang3</artifactId>
                          <version>3.11</version>
                      </dependency>
                      <dependency>
                          <groupId>commons-lang</groupId>
                          <artifactId>commons-lang</artifactId>
                          <version>2.6</version>
                      </dependency>
                  </dependencies>
              </project>
              """,
            """
              <project>
                  <groupId>com.example.app</groupId>
                  <artifactId>my-app</artifactId>
                  <version>1</version>
                  <dependencies>
                      <dependency>
                          <groupId>org.apache.commons</groupId>
                          <artifactId>commons-lang3</artifactId>
                          <version>3.11</version>
                      </dependency>
                  </dependencies>
              </project>
              """
          )
        );
    }

    @Test
    void changeMavenDependencyManagementPomImport() {
        rewriteRun(
          spec -> spec.recipe(new ChangeDependency(
            "org.springframework.boot", "spring-boot-dependencies",
            "io.micronaut.platform", "micronaut-parent",
            "4.3.4", null, null, null
          )),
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
                              <groupId>org.springframework.boot</groupId>
                              <artifactId>spring-boot-dependencies</artifactId>
                              <version>2.5.0</version>
                              <type>pom</type>
                              <scope>import</scope>
                          </dependency>
                      </dependencies>
                  </dependencyManagement>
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
                              <groupId>io.micronaut.platform</groupId>
                              <artifactId>micronaut-parent</artifactId>
                              <version>4.3.4</version>
                              <type>pom</type>
                              <scope>import</scope>
                          </dependency>
                      </dependencies>
                  </dependencyManagement>
              </project>
              """
          )
        );
    }

    @Test
    void validateCascadesToRecipes() {
        var validate = new ChangeDependency(
          "org.springframework.boot", "spring-boot-dependencies",
          "org.springframework.boot", "spring-boot-dependencies",
          "3.2.2", null, null, null
        ).validate(new InMemoryExecutionContext());
        assertThat(validate.failures())
          .hasSize(2)
          .allMatch(failure -> failure.getMessage().contains("must be different"));
    }

    // io.spring.dependency-management 1.0 uses Gradle APIs that Gradle 9 removed
    @Test
    void doNotPinWhenNotVersionedGradle() {
        rewriteRun(
          spec -> spec
            .beforeRecipe(withToolingApi("8.14.5"))
            .recipe(new ChangeDependency("mysql", "mysql-connector-java", "com.mysql", "mysql-connector-j", "8.0.x", null, null, null)),
          //language=groovy
          buildGradle(
            """
              plugins {
                id 'java'
                id 'org.springframework.boot' version '2.6.1'
                id 'io.spring.dependency-management' version '1.0.11.RELEASE'
              }

              repositories {
                 mavenCentral()
              }

              dependencies {
                  runtimeOnly 'mysql:mysql-connector-java'
              }
              """,
            """
              plugins {
                id 'java'
                id 'org.springframework.boot' version '2.6.1'
                id 'io.spring.dependency-management' version '1.0.11.RELEASE'
              }

              repositories {
                 mavenCentral()
              }

              dependencies {
                  runtimeOnly 'com.mysql:mysql-connector-j'
              }
              """
          )
        );
    }

    // io.spring.dependency-management 1.0 uses Gradle APIs that Gradle 9 removed
    @Test
    void pinWhenOverrideManagedVersionGradle() {
        rewriteRun(
          spec -> spec
            .beforeRecipe(withToolingApi("8.14.5"))
            .recipe(new ChangeDependency("mysql", "mysql-connector-java", "com.mysql", "mysql-connector-j", "8.0.x", null, true, null)),
          //language=groovy
          buildGradle(
            """
              plugins {
                id 'java'
                id 'org.springframework.boot' version '2.6.1'
                id 'io.spring.dependency-management' version '1.0.11.RELEASE'
              }

              repositories {
                 mavenCentral()
              }

              dependencies {
                  runtimeOnly 'mysql:mysql-connector-java'
              }
              """,
            """
              plugins {
                id 'java'
                id 'org.springframework.boot' version '2.6.1'
                id 'io.spring.dependency-management' version '1.0.11.RELEASE'
              }

              repositories {
                 mavenCentral()
              }

              dependencies {
                  runtimeOnly 'com.mysql:mysql-connector-j:8.0.33'
              }
              """
          )
        );
    }

    // io.spring.dependency-management 1.0 uses Gradle APIs that Gradle 9 removed
    @Test
    void leaveGradleManagedDependencyWhenDisabled() {
        rewriteRun(
          spec -> spec
            .beforeRecipe(withToolingApi("8.14.5"))
            .recipe(new ChangeDependency("commons-lang", "commons-lang", "org.apache.commons", "commons-lang3", "3.11.x", null, null, false)),
          //language=groovy
          buildGradle(
            """
              plugins {
                id 'java'
                id 'io.spring.dependency-management' version '1.0.11.RELEASE'
              }

              repositories {
                  mavenCentral()
              }

              dependencyManagement {
                  dependencies {
                      dependency 'commons-lang:commons-lang:2.6'
                  }
              }

              dependencies {
                  implementation 'commons-lang:commons-lang:2.6'
              }
              """,
            """
              plugins {
                id 'java'
                id 'io.spring.dependency-management' version '1.0.11.RELEASE'
              }

              repositories {
                  mavenCentral()
              }

              dependencyManagement {
                  dependencies {
                      dependency 'commons-lang:commons-lang:2.6'
                  }
              }

              dependencies {
                  implementation 'org.apache.commons:commons-lang3:3.11'
              }
              """
          )
        );
    }

    @Test
    void instanceName() {
        // A composite recipe lists many ChangeDependency instances, and without the coordinates
        // in the name they are indistinguishable from one another.
        var cd = new ChangeDependency("org.springframework.boot", "spring-boot-starter-web",
          null, "spring-boot-starter-webmvc", "4.0.x", null, null, null);
        assertThat(cd.getInstanceName())
          .isEqualTo("Change Gradle or Maven dependency `org.springframework.boot:spring-boot-starter-web`");
    }

    @Test
    void instanceNameOmitsTheSuffixWhenUnconfigured() {
        var cd = new ChangeDependency(null, null, null, null, null, null, null, null);
        assertThat(cd.getInstanceName()).isEqualTo(cd.getDisplayName());
    }

    @Test
    void declaresMavenMetadataFailuresDataTable() {
        var cd = new ChangeDependency("org.springframework.boot", "spring-boot-starter-web",
          null, "spring-boot-starter-webmvc", "4.0.x", null, null, null);
        assertThat(cd.getDataTableDescriptors())
          .extracting(DataTableDescriptor::getName)
          .contains(MavenMetadataFailures.class.getName());
    }

    @Test
    void invalidVersionIsInvalid() {
        var cd = new ChangeDependency("junit", "junit", "org.junit", null, "latest.bogus", null, null, null);
        assertThat(cd.validate().isValid()).isFalse();
        assertThat(cd.validate(new InMemoryExecutionContext()).isValid()).isFalse();
    }

    @Nested
    class NoChange {
        @Test
        void leavePluginDependenciesWhenDisabled() {
            rewriteRun(
              spec -> spec.recipe(new ChangeDependency(
                "org.liquibase", "liquibase-core", "org.springframework.boot", "spring-boot-starter-liquibase",
                "4.0.0", null, null, null, false
              )),
              pomXml(
                """
                  <project>
                      <modelVersion>4.0.0</modelVersion>
                      <groupId>org.example</groupId>
                      <artifactId>example</artifactId>
                      <version>1.0</version>
                      <build>
                          <plugins>
                              <plugin>
                                  <groupId>org.liquibase</groupId>
                                  <artifactId>liquibase-maven-plugin</artifactId>
                                  <version>4.24.0</version>
                                  <dependencies>
                                      <dependency>
                                          <groupId>org.liquibase</groupId>
                                          <artifactId>liquibase-core</artifactId>
                                          <version>4.24.0</version>
                                      </dependency>
                                  </dependencies>
                              </plugin>
                          </plugins>
                      </build>
                  </project>
                  """
              )
            );
        }
    }

    @Nested
    class FamilyPattern {

        private ChangeDependency toReload4j() {
            return new ChangeDependency("org.slf4j", "slf4j-log4j12", null, "slf4j-reload4j", "2.x",
              null, null, null, null, "org.slf4j*");
        }

        @Test
        void mavenTakesVersionPropertyOfFamilyMember() {
            rewriteRun(
              spec -> spec.recipe(toReload4j()),
              //language=xml
              pomXml(
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <properties>
                          <slf4j.version>1.7.36</slf4j.version>
                      </properties>
                      <dependencies>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-api</artifactId>
                              <version>${slf4j.version}</version>
                          </dependency>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-log4j12</artifactId>
                              <version>1.7.30</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """,
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <properties>
                          <slf4j.version>1.7.36</slf4j.version>
                      </properties>
                      <dependencies>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-api</artifactId>
                              <version>${slf4j.version}</version>
                          </dependency>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-reload4j</artifactId>
                              <version>${slf4j.version}</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """
              )
            );
        }

        @Test
        void mavenTakesVersionPropertyOfManagedFamilyMember() {
            rewriteRun(
              spec -> spec.recipe(toReload4j()),
              //language=xml
              pomXml(
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <properties>
                          <slf4j.version>1.7.36</slf4j.version>
                      </properties>
                      <dependencyManagement>
                          <dependencies>
                              <dependency>
                                  <groupId>org.slf4j</groupId>
                                  <artifactId>slf4j-api</artifactId>
                                  <version>${slf4j.version}</version>
                              </dependency>
                          </dependencies>
                      </dependencyManagement>
                      <dependencies>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-api</artifactId>
                          </dependency>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-log4j12</artifactId>
                              <version>1.7.30</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """,
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <properties>
                          <slf4j.version>1.7.36</slf4j.version>
                      </properties>
                      <dependencyManagement>
                          <dependencies>
                              <dependency>
                                  <groupId>org.slf4j</groupId>
                                  <artifactId>slf4j-api</artifactId>
                                  <version>${slf4j.version}</version>
                              </dependency>
                          </dependencies>
                      </dependencyManagement>
                      <dependencies>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-api</artifactId>
                          </dependency>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-reload4j</artifactId>
                              <version>${slf4j.version}</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """
              )
            );
        }

        @Test
        void mavenTakesVersionPropertyThatParentManagesFamilyMemberAt() {
            rewriteRun(
              spec -> spec.recipe(toReload4j()),
              mavenProject("parent",
                //language=xml
                pomXml(
                  """
                    <project>
                        <groupId>com.mycompany.app</groupId>
                        <artifactId>parent</artifactId>
                        <version>1</version>
                        <packaging>pom</packaging>
                        <modules>
                            <module>my-app</module>
                        </modules>
                        <properties>
                            <logging-api.version>1.7.36</logging-api.version>
                        </properties>
                        <dependencyManagement>
                            <dependencies>
                                <dependency>
                                    <groupId>org.slf4j</groupId>
                                    <artifactId>slf4j-api</artifactId>
                                    <version>${logging-api.version}</version>
                                </dependency>
                            </dependencies>
                        </dependencyManagement>
                    </project>
                    """
                ),
                mavenProject("my-app",
                  //language=xml
                  pomXml(
                    """
                      <project>
                          <parent>
                              <groupId>com.mycompany.app</groupId>
                              <artifactId>parent</artifactId>
                              <version>1</version>
                          </parent>
                          <artifactId>my-app</artifactId>
                          <dependencies>
                              <dependency>
                                  <groupId>org.slf4j</groupId>
                                  <artifactId>slf4j-api</artifactId>
                              </dependency>
                              <dependency>
                                  <groupId>org.slf4j</groupId>
                                  <artifactId>slf4j-log4j12</artifactId>
                                  <version>1.7.30</version>
                              </dependency>
                          </dependencies>
                      </project>
                      """,
                    """
                      <project>
                          <parent>
                              <groupId>com.mycompany.app</groupId>
                              <artifactId>parent</artifactId>
                              <version>1</version>
                          </parent>
                          <artifactId>my-app</artifactId>
                          <dependencies>
                              <dependency>
                                  <groupId>org.slf4j</groupId>
                                  <artifactId>slf4j-api</artifactId>
                              </dependency>
                              <dependency>
                                  <groupId>org.slf4j</groupId>
                                  <artifactId>slf4j-reload4j</artifactId>
                                  <version>${logging-api.version}</version>
                              </dependency>
                          </dependencies>
                      </project>
                      """
                  )
                )
              )
            );
        }

        @Test
        void mavenTakesNewVersionWithoutFamilyMember() {
            rewriteRun(
              spec -> spec.recipe(new ChangeDependency("org.slf4j", "slf4j-log4j12", null, "slf4j-reload4j", "1.7.36",
                null, null, null, null, "org.slf4j*")),
              //language=xml
              pomXml(
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <dependencies>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-log4j12</artifactId>
                              <version>1.7.30</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """,
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <dependencies>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-reload4j</artifactId>
                              <version>1.7.36</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """
              )
            );
        }

        @Test
        void mavenKeepsVersionOfNewDependencyDeclaredAlready() {
            rewriteRun(
              spec -> spec.recipe(toReload4j()),
              //language=xml
              pomXml(
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <dependencies>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-api</artifactId>
                              <version>1.7.30</version>
                          </dependency>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-log4j12</artifactId>
                              <version>1.7.30</version>
                          </dependency>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-reload4j</artifactId>
                              <version>1.7.36</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """,
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <dependencies>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-api</artifactId>
                              <version>1.7.30</version>
                          </dependency>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-reload4j</artifactId>
                              <version>1.7.36</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """
              )
            );
        }

        @Test
        void gradleTakesVersionOfFamilyMember() {
            rewriteRun(
              spec -> spec.beforeRecipe(withToolingApi()).recipe(toReload4j()),
              //language=groovy
              buildGradle(
                """
                  plugins {
                      id "java-library"
                  }

                  repositories {
                      mavenCentral()
                  }

                  dependencies {
                      implementation "org.slf4j:slf4j-api:1.7.36"
                      implementation "org.slf4j:slf4j-log4j12:1.7.30"
                  }
                  """,
                """
                  plugins {
                      id "java-library"
                  }

                  repositories {
                      mavenCentral()
                  }

                  dependencies {
                      implementation "org.slf4j:slf4j-api:1.7.36"
                      implementation "org.slf4j:slf4j-reload4j:1.7.36"
                  }
                  """
              )
            );
        }
    }
}
