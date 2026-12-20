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

import org.intellij.lang.annotations.Language;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openrewrite.DocumentExample;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.config.DataTableDescriptor;
import org.openrewrite.java.JavaParser;
import org.openrewrite.maven.table.MavenMetadataFailures;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openrewrite.gradle.Assertions.buildGradle;
import static org.openrewrite.gradle.Assertions.buildGradleKts;
import static org.openrewrite.gradle.toolingapi.Assertions.withToolingApi;
import static org.openrewrite.java.Assertions.*;
import static org.openrewrite.maven.Assertions.pomXml;

class AddDependencyTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.parser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(), "guava-33"));
    }

    @Language("java")
    private final String usingGuavaIntMath = """
          import com.google.common.math.IntMath;
          public class A {
              boolean getMap() {
                  return IntMath.isPrime(5);
              }
          }
      """;

    @DocumentExample
    @Test
    void addMavenDependencyWithOnlyIfUsingTestScope() {
        rewriteRun(
          spec -> spec
            .recipe(addDependency("com.google.guava:guava:29.0-jre", "com.google.common.math.IntMath", "test")),
          mavenProject("project",
            srcTestJava(
              java(usingGuavaIntMath)
            ),
            //language=xml
            pomXml(
              """
                <project>
                    <groupId>com.mycompany.app</groupId>
                    <artifactId>my-app</artifactId>
                    <version>1</version>
                </project>
                """,
              """
                <project>
                    <groupId>com.mycompany.app</groupId>
                    <artifactId>my-app</artifactId>
                    <version>1</version>
                    <dependencies>
                        <dependency>
                            <groupId>com.google.guava</groupId>
                            <artifactId>guava</artifactId>
                            <version>29.0-jre</version>
                            <scope>test</scope>
                        </dependency>
                    </dependencies>
                </project>
                """
            )
          )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"com.google.common.math.*", "com.google.common.math.IntMath"})
    void addGradleDependencyWithOnlyIfUsingTestScope(String onlyIfUsing) {
        rewriteRun(
          spec -> spec.beforeRecipe(withToolingApi()).recipe(addDependency("com.google.guava:guava:29.0-jre", onlyIfUsing, null)),
          mavenProject("project",
            srcTestJava(
              java(usingGuavaIntMath)
            ),
            //language=groovy
            buildGradle(
              """
                plugins {
                    id "java-library"
                }
                
                repositories {
                    mavenCentral()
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
                    testImplementation "com.google.guava:guava:29.0-jre"
                }
                """
            )
          )
        );
    }

    @Test
    void addGradleKotlinDslDependency() {
        rewriteRun(
          spec -> spec.beforeRecipe(withToolingApi()).recipe(addDependency("com.google.guava:guava:29.0-jre", "com.google.common.math.IntMath", null)),
          mavenProject("project",
            srcTestJava(
              java(usingGuavaIntMath)
            ),
            //language=kotlin
            buildGradleKts(
              """
                plugins {
                    `java-library`
                }

                repositories {
                    mavenCentral()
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
                    testImplementation("com.google.guava:guava:29.0-jre")
                }
                """
            )
          )
        );
    }

    @Test
    void declaresMavenMetadataFailuresDataTable() {
        assertThat(addDependency("com.google.guava:guava:29.0-jre", "com.google.common.math.IntMath", null).getDataTableDescriptors())
          .extracting(DataTableDescriptor::getName)
          .contains(MavenMetadataFailures.class.getName());
    }

    @Test
    void instanceNameShowsTheDependencyBeingAdded() {
        var recipe = addDependency("com.google.guava:guava:29.0-jre", "com.google.common.math.IntMath", null);
        assertThat(recipe.getInstanceName()).isEqualTo(recipe.getDisplayName() + " `com.google.guava:guava:29.0-jre`");
    }

    @Test
    void instanceNameOmitsTheVersionWhenNotGiven() {
        var recipe = addDependency("com.google.guava:guava", "com.google.common.math.IntMath", null);
        assertThat(recipe.getInstanceName()).isEqualTo(recipe.getDisplayName() + " `com.google.guava:guava`");
    }

    @Test
    void instanceNameOmitsTheSuffixWhenUnconfigured() {
        var recipe = new AddDependency(null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        assertThat(recipe.getInstanceName()).isEqualTo(recipe.getDisplayName());
    }


    @Nested
    class ScopeFrom {

        @Test
        void mavenTakesScopeOfMatchingDeclaration() {
            rewriteRun(
              spec -> spec.recipe(new AddDependency("com.google.guava", "guava", "29.0-jre", null,
                "com.google.common.math.IntMath", null, null, null, null, null, null, null, null, null,
                "com.google.guava:failureaccess")),
              mavenProject("project",
                srcMainJava(
                  java(usingGuavaIntMath)
                ),
                //language=xml
                pomXml(
                  """
                    <project>
                        <groupId>com.mycompany.app</groupId>
                        <artifactId>my-app</artifactId>
                        <version>1</version>
                        <dependencies>
                            <dependency>
                                <groupId>com.google.guava</groupId>
                                <artifactId>failureaccess</artifactId>
                                <version>1.0.1</version>
                                <scope>provided</scope>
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
                                <groupId>com.google.guava</groupId>
                                <artifactId>failureaccess</artifactId>
                                <version>1.0.1</version>
                                <scope>provided</scope>
                            </dependency>
                            <dependency>
                                <groupId>com.google.guava</groupId>
                                <artifactId>guava</artifactId>
                                <version>29.0-jre</version>
                                <scope>provided</scope>
                            </dependency>
                        </dependencies>
                    </project>
                    """
                )
              )
            );
        }

        @Test
        void mavenTakesWidestScopeOfMatchingDeclarations() {
            rewriteRun(
              spec -> spec.recipe(new AddDependency("com.google.guava", "guava", "29.0-jre", null,
                "com.google.common.math.IntMath", null, null, null, null, null, null, null, null, null,
                "com.google.*")),
              mavenProject("project",
                srcMainJava(
                  java(usingGuavaIntMath)
                ),
                //language=xml
                pomXml(
                  """
                    <project>
                        <groupId>com.mycompany.app</groupId>
                        <artifactId>my-app</artifactId>
                        <version>1</version>
                        <dependencies>
                            <dependency>
                                <groupId>com.google.code.findbugs</groupId>
                                <artifactId>jsr305</artifactId>
                                <version>3.0.2</version>
                                <scope>test</scope>
                            </dependency>
                            <dependency>
                                <groupId>com.google.guava</groupId>
                                <artifactId>failureaccess</artifactId>
                                <version>1.0.1</version>
                                <scope>provided</scope>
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
                                <groupId>com.google.code.findbugs</groupId>
                                <artifactId>jsr305</artifactId>
                                <version>3.0.2</version>
                                <scope>test</scope>
                            </dependency>
                            <dependency>
                                <groupId>com.google.guava</groupId>
                                <artifactId>failureaccess</artifactId>
                                <version>1.0.1</version>
                                <scope>provided</scope>
                            </dependency>
                            <dependency>
                                <groupId>com.google.guava</groupId>
                                <artifactId>guava</artifactId>
                                <version>29.0-jre</version>
                                <scope>provided</scope>
                            </dependency>
                        </dependencies>
                    </project>
                    """
                )
              )
            );
        }

        @Test
        void takesScopeOfDeclarationAnEarlierRecipeChanged() {
            rewriteRun(
              spec -> spec.recipes(
                new ChangeDependency("com.google.guava", "failureaccess", "com.google.code.findbugs", "jsr305", "3.0.2",
                  null, null, null),
                new AddDependency("com.google.guava", "guava", "29.0-jre", null,
                  "com.google.common.math.IntMath", null, null, null, null, null, null, null, null, null,
                  "com.google.guava:failureaccess")),
              mavenProject("project",
                srcMainJava(
                  java(usingGuavaIntMath)
                ),
                //language=xml
                pomXml(
                  """
                    <project>
                        <groupId>com.mycompany.app</groupId>
                        <artifactId>my-app</artifactId>
                        <version>1</version>
                        <dependencies>
                            <dependency>
                                <groupId>com.google.guava</groupId>
                                <artifactId>failureaccess</artifactId>
                                <version>1.0.1</version>
                                <scope>provided</scope>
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
                                <groupId>com.google.code.findbugs</groupId>
                                <artifactId>jsr305</artifactId>
                                <version>3.0.2</version>
                                <scope>provided</scope>
                            </dependency>
                            <dependency>
                                <groupId>com.google.guava</groupId>
                                <artifactId>guava</artifactId>
                                <version>29.0-jre</version>
                                <scope>provided</scope>
                            </dependency>
                        </dependencies>
                    </project>
                    """
                )
              )
            );
        }

        @Test
        void mavenInfersScopeWithoutMatchingDeclaration() {
            rewriteRun(
              spec -> spec.recipe(new AddDependency("com.google.guava", "guava", "29.0-jre", null,
                "com.google.common.math.IntMath", null, null, null, null, null, null, null, null, null,
                "com.google.guava:failureaccess")),
              mavenProject("project",
                srcMainJava(
                  java(usingGuavaIntMath)
                ),
                //language=xml
                pomXml(
                  """
                    <project>
                        <groupId>com.mycompany.app</groupId>
                        <artifactId>my-app</artifactId>
                        <version>1</version>
                    </project>
                    """,
                  """
                    <project>
                        <groupId>com.mycompany.app</groupId>
                        <artifactId>my-app</artifactId>
                        <version>1</version>
                        <dependencies>
                            <dependency>
                                <groupId>com.google.guava</groupId>
                                <artifactId>guava</artifactId>
                                <version>29.0-jre</version>
                            </dependency>
                        </dependencies>
                    </project>
                    """
                )
              )
            );
        }

        @Test
        void explicitScopeTakesPrecedence() {
            rewriteRun(
              spec -> spec.recipe(new AddDependency("com.google.guava", "guava", "29.0-jre", null,
                "com.google.common.math.IntMath", null, null, null, null, "runtime", null, null, null, null,
                "com.google.guava:failureaccess")),
              mavenProject("project",
                srcMainJava(
                  java(usingGuavaIntMath)
                ),
                //language=xml
                pomXml(
                  """
                    <project>
                        <groupId>com.mycompany.app</groupId>
                        <artifactId>my-app</artifactId>
                        <version>1</version>
                        <dependencies>
                            <dependency>
                                <groupId>com.google.guava</groupId>
                                <artifactId>failureaccess</artifactId>
                                <version>1.0.1</version>
                                <scope>provided</scope>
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
                                <groupId>com.google.guava</groupId>
                                <artifactId>failureaccess</artifactId>
                                <version>1.0.1</version>
                                <scope>provided</scope>
                            </dependency>
                            <dependency>
                                <groupId>com.google.guava</groupId>
                                <artifactId>guava</artifactId>
                                <version>29.0-jre</version>
                                <scope>runtime</scope>
                            </dependency>
                        </dependencies>
                    </project>
                    """
                )
              )
            );
        }

        @Test
        void gradleTakesConfigurationOfMatchingDeclaration() {
            rewriteRun(
              spec -> spec.beforeRecipe(withToolingApi()).recipe(new AddDependency("com.google.guava", "guava", "29.0-jre", null,
                "com.google.common.math.IntMath", null, null, null, null, null, null, null, null, null,
                "com.google.guava:failureaccess")),
              mavenProject("project",
                srcMainJava(
                  java(usingGuavaIntMath)
                ),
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
                        compileOnly "com.google.guava:failureaccess:1.0.1"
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
                        compileOnly "com.google.guava:failureaccess:1.0.1"
                        compileOnly "com.google.guava:guava:29.0-jre"
                    }
                    """
                )
              )
            );
        }
    }

    @Nested
    class FamilyPattern {

        @Test
        void takesVersionPropertyOfManagedFamilyMember() {
            rewriteRun(
              spec -> spec.recipe(new AddDependency("com.fasterxml.jackson.core", "jackson-databind", "2.x", null,
                null, null, "com.fasterxml.jackson*", null, null, null, null, null, null, null, null)),
              //language=xml
              pomXml(
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <properties>
                          <jackson.version>2.17.2</jackson.version>
                      </properties>
                      <dependencyManagement>
                          <dependencies>
                              <dependency>
                                  <groupId>com.fasterxml.jackson.core</groupId>
                                  <artifactId>jackson-core</artifactId>
                                  <version>${jackson.version}</version>
                              </dependency>
                          </dependencies>
                      </dependencyManagement>
                      <dependencies>
                          <dependency>
                              <groupId>com.fasterxml.jackson.core</groupId>
                              <artifactId>jackson-core</artifactId>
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
                          <jackson.version>2.17.2</jackson.version>
                      </properties>
                      <dependencyManagement>
                          <dependencies>
                              <dependency>
                                  <groupId>com.fasterxml.jackson.core</groupId>
                                  <artifactId>jackson-core</artifactId>
                                  <version>${jackson.version}</version>
                              </dependency>
                          </dependencies>
                      </dependencyManagement>
                      <dependencies>
                          <dependency>
                              <groupId>com.fasterxml.jackson.core</groupId>
                              <artifactId>jackson-core</artifactId>
                          </dependency>
                          <dependency>
                              <groupId>com.fasterxml.jackson.core</groupId>
                              <artifactId>jackson-databind</artifactId>
                              <version>${jackson.version}</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """
              )
            );
        }

        @Test
        void declaresWhereTransitiveCopyIsOlderThanFamily() {
            rewriteRun(
              spec -> spec.recipe(new AddDependency("com.fasterxml.jackson.core", "jackson-core", "2.x", null,
                null, null, "com.fasterxml.jackson*", null, null, null, null, null, null, true, null)),
              //language=xml
              pomXml(
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <dependencies>
                          <dependency>
                              <groupId>com.fasterxml.jackson.datatype</groupId>
                              <artifactId>jackson-datatype-joda</artifactId>
                              <version>2.8.11</version>
                          </dependency>
                          <dependency>
                              <groupId>com.fasterxml.jackson.core</groupId>
                              <artifactId>jackson-databind</artifactId>
                              <version>2.9.9</version>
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
                              <groupId>com.fasterxml.jackson.core</groupId>
                              <artifactId>jackson-core</artifactId>
                              <version>2.9.9</version>
                          </dependency>
                          <dependency>
                              <groupId>com.fasterxml.jackson.datatype</groupId>
                              <artifactId>jackson-datatype-joda</artifactId>
                              <version>2.8.11</version>
                          </dependency>
                          <dependency>
                              <groupId>com.fasterxml.jackson.core</groupId>
                              <artifactId>jackson-databind</artifactId>
                              <version>2.9.9</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """
              )
            );
        }

        @Test
        void leavesOlderTransitiveCopyToDependencyManagement() {
            rewriteRun(
              spec -> spec.recipe(new AddDependency("com.fasterxml.jackson.core", "jackson-core", "2.x", null,
                null, null, "com.fasterxml.jackson*", null, null, null, null, null, null, true, null)),
              //language=xml
              pomXml(
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <dependencyManagement>
                          <dependencies>
                              <dependency>
                                  <groupId>com.fasterxml.jackson.core</groupId>
                                  <artifactId>jackson-core</artifactId>
                                  <version>2.8.11</version>
                              </dependency>
                          </dependencies>
                      </dependencyManagement>
                      <dependencies>
                          <dependency>
                              <groupId>com.fasterxml.jackson.core</groupId>
                              <artifactId>jackson-databind</artifactId>
                              <version>2.9.9</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """
              )
            );
        }

        @Test
        void acceptsTransitiveCopyAtFamilyVersion() {
            rewriteRun(
              spec -> spec.recipe(new AddDependency("com.fasterxml.jackson.core", "jackson-core", "2.x", null,
                null, null, "com.fasterxml.jackson*", null, null, null, null, null, null, true, null)),
              //language=xml
              pomXml(
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <dependencies>
                          <dependency>
                              <groupId>com.fasterxml.jackson.core</groupId>
                              <artifactId>jackson-databind</artifactId>
                              <version>2.9.9</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """
              )
            );
        }

        @Test
        void alignsOnMajorMinorWhereVersionSchemesDiffer() {
            rewriteRun(
              spec -> spec.recipe(new AddDependency("com.fasterxml.jackson.core", "jackson-annotations", "2.x", null,
                null, null, "com.fasterxml.jackson*", null, null, null, null, null, null, null, null)),
              //language=xml
              pomXml(
                """
                  <project>
                      <groupId>com.mycompany.app</groupId>
                      <artifactId>my-app</artifactId>
                      <version>1</version>
                      <dependencies>
                          <dependency>
                              <groupId>com.fasterxml.jackson.core</groupId>
                              <artifactId>jackson-core</artifactId>
                              <version>2.20.0</version>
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
                              <groupId>com.fasterxml.jackson.core</groupId>
                              <artifactId>jackson-annotations</artifactId>
                              <version>2.20</version>
                          </dependency>
                          <dependency>
                              <groupId>com.fasterxml.jackson.core</groupId>
                              <artifactId>jackson-core</artifactId>
                              <version>2.20.0</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """
              )
            );
        }
    }

    private AddDependency addDependency(String gav, String onlyIfUsing, @Nullable String scope) {
        String[] gavParts = gav.split(":");
        return new AddDependency(
          gavParts[0],
          gavParts[1],
          gavParts.length < 3 ? null : gavParts[2],
          null,
          onlyIfUsing,
          gavParts.length < 4 ? null : gavParts[3],
          null,
          null,
          null,
          scope,
          null,
          null,
          null,
          null
        );
    }

    @Test
    void invalidVersionIsInvalid() {
        assertThat(new AddDependency("junit", "junit", "latest.bogus", null, null, null, null, null, null, null, null, null, null, null)
          .validate().isValid()).isFalse();
    }
}
