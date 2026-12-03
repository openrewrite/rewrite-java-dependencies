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

import lombok.AccessLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.maven.table.DependencyVersionDecisions;
import org.openrewrite.maven.table.MavenMetadataFailures;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static java.util.Objects.requireNonNull;

@EqualsAndHashCode(callSuper = false)
@Getter
@RequiredArgsConstructor
public class UpgradeDependencyVersion extends ScanningRecipe<UpgradeDependencyVersion.Accumulator> {
    // Populated by the Gradle and Maven delegates. Listed here so that getDataTableDescriptors() advertises it
    private final transient MavenMetadataFailures metadataFailures = new MavenMetadataFailures(this);

    private final transient DependencyVersionDecisions dependencyVersionDecisions = new DependencyVersionDecisions(this);

    @Option(displayName = "Group ID",
            description = "The first part of a dependency coordinate `com.google.guava:guava:VERSION`. This can be a glob expression.",
            example = "com.fasterxml.jackson*")
    private final String groupId;

    @Option(displayName = "Artifact ID",
            description = "The second part of a dependency coordinate `com.google.guava:guava:VERSION`. This can be a glob expression.",
            example = "jackson-module*")
    private final String artifactId;

    @Option(displayName = "New version",
            description = "An exact version number or node-style semver selector used to select the version number. " +
                          "You can also use `latest.release` for the latest available release version, " +
                          "`latest.integration` to include pre-release and snapshot versions, and `latest.patch` for patch updates " +
                          "if the current version is a valid semantic version. For more details, you can look at the documentation " +
                          "page of [version selectors](https://docs.openrewrite.org/reference/dependency-version-selectors).",
            example = "29.x")
    private final String newVersion;

    @Option(displayName = "Version pattern",
            description = "Allows version selection to be extended beyond the original Node Semver semantics. So for example, " +
                          "setting `newVersion` to \"25-29\" can be paired with a metadata pattern of \"-jre\" to select Guava 29.0-jre.",
            example = "-jre",
            required = false)
    @Nullable
    private final String versionPattern;

    @Option(displayName = "Override managed version",
            description = "For Maven only, this flag can be set to explicitly override a managed " +
                          "dependency's version. The default for this flag is `false`.",
            required = false)
    @Nullable
    private final Boolean overrideManagedVersion;

    @Option(displayName = "Retain versions",
            description = "For Maven only, accepts a list of GAVs. For each GAV, if it is a project direct dependency, and it is removed " +
                          "from dependency management after the changes from this recipe, then it will be retained with an explicit version. " +
                          "The version can be omitted from the GAV to use the old value from dependency management.",
            example = "com.jcraft:jsch",
            required = false)
    @Nullable
    private final List<String> retainVersions;

    final String displayName = "Upgrade Gradle or Maven dependency versions";

    final String description = "For Gradle projects, upgrade the version of a dependency in a `build.gradle` or `build.gradle.kts` file. " +
            "Supports updating dependency declarations of various forms:\n" +
            " * `String` notation: `\"group:artifact:version\"`\n" +
            " * `Map` notation: `group: 'group', name: 'artifact', version: 'version'`\n" +
            "It is possible to update version numbers which are defined earlier in the same file in variable declarations, " +
            "in `gradle.properties`, or in a version catalog.\n\n" +
            "For Maven projects, upgrade the version of a dependency by specifying a group ID and an " +
            "artifact ID using Node Semver advanced range selectors, allowing more precise control over version " +
            "updates to patch or minor releases.";

    @Override
    public String getInstanceNameSuffix() {
        // Null when rendering the descriptor of an unconfigured recipe
        if (groupId == null || artifactId == null) {
            return "";
        }
        if (newVersion == null) {
            return String.format("`%s:%s`", groupId, artifactId);
        }
        return String.format("`%s:%s:%s`", groupId, artifactId, newVersion);
    }

    @Override
    public Validated<Object> validate() {
        return super.validate()
                .and(getUpgradeGradleDependencyVersion().validate())
                .and(getUpgradeMavenDependencyVersion().validate());
    }

    @Override
    public Accumulator getInitialValue(ExecutionContext ctx) {
        return new Accumulator(
                getUpgradeMavenDependencyVersion().getInitialValue(ctx),
                getUpgradeGradleDependencyVersion().getInitialValue(ctx)
        );
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Accumulator acc) {
        TreeVisitor<?, ExecutionContext> mavenScanner = getUpgradeMavenDependencyVersion().getScanner(acc.mavenAccumulator);
        TreeVisitor<?, ExecutionContext> gradleScanner = getUpgradeGradleDependencyVersion().getScanner(acc.gradleAccumulator);
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public boolean isAcceptable(SourceFile sourceFile, ExecutionContext ctx) {
                return mavenScanner.isAcceptable(sourceFile, ctx) || gradleScanner.isAcceptable(sourceFile, ctx);
            }

            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (mavenScanner.isAcceptable((SourceFile) requireNonNull(tree), ctx)) {
                    return mavenScanner.visit(tree, ctx);
                }
                if (gradleScanner.isAcceptable((SourceFile) tree, ctx)) {
                    return gradleScanner.visit(tree, ctx);
                }
                return tree;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Accumulator acc) {
        TreeVisitor<?, ExecutionContext> mavenVisitor = getUpgradeMavenDependencyVersion().getVisitor(acc.mavenAccumulator);
        TreeVisitor<?, ExecutionContext> gradleVisitor = getUpgradeGradleDependencyVersion().getVisitor(acc.gradleAccumulator);
        return new TreeVisitor<Tree, ExecutionContext>() {

            @Override
            public boolean isAcceptable(SourceFile sourceFile, ExecutionContext ctx) {
                return mavenVisitor.isAcceptable(sourceFile, ctx) || gradleVisitor.isAcceptable(sourceFile, ctx);
            }

            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (!(tree instanceof SourceFile)) {
                    return tree;
                }
                Tree t = tree;
                if (mavenVisitor.isAcceptable((SourceFile) tree, ctx)) {
                    t = mavenVisitor.visit(tree, ctx);
                } else if (gradleVisitor.isAcceptable((SourceFile) tree, ctx)) {
                    t = gradleVisitor.visit(t, ctx);
                }
                return t;
            }
        };
    }

    @Getter(AccessLevel.NONE)
    private final transient AtomicReference<org.openrewrite.maven.UpgradeDependencyVersion> mavenDelegate = new AtomicReference<>();

    @Getter(AccessLevel.NONE)
    private final transient AtomicReference<org.openrewrite.gradle.UpgradeDependencyVersion> gradleDelegate = new AtomicReference<>();

    org.openrewrite.maven.UpgradeDependencyVersion getUpgradeMavenDependencyVersion() {
        org.openrewrite.maven.UpgradeDependencyVersion recipe = mavenDelegate.get();
        if (recipe == null) {
            recipe = new org.openrewrite.maven.UpgradeDependencyVersion(groupId, artifactId, newVersion, versionPattern, overrideManagedVersion, retainVersions);
            mavenDelegate.set(recipe);
        }
        return recipe;
    }

    public org.openrewrite.gradle.UpgradeDependencyVersion getUpgradeGradleDependencyVersion() {
        org.openrewrite.gradle.UpgradeDependencyVersion recipe = gradleDelegate.get();
        if (recipe == null) {
            recipe = new org.openrewrite.gradle.UpgradeDependencyVersion(groupId, artifactId, newVersion, versionPattern);
            gradleDelegate.set(recipe);
        }
        return recipe;
    }

    @Data
    public static final class Accumulator {
        private final org.openrewrite.maven.UpgradeDependencyVersion.Accumulator mavenAccumulator;
        private final org.openrewrite.gradle.UpgradeDependencyVersion.DependencyVersionState gradleAccumulator;
    }
}
