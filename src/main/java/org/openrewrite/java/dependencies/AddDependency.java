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

import com.fasterxml.jackson.annotation.JsonCreator;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.gradle.marker.GradleProject;
import org.openrewrite.gradle.trait.GradleDependency;
import org.openrewrite.maven.table.MavenMetadataFailures;
import org.openrewrite.maven.tree.MavenResolutionResult;
import org.openrewrite.maven.tree.ResolvedDependency;
import org.openrewrite.maven.tree.ResolvedPom;
import org.openrewrite.maven.tree.Version;
import org.openrewrite.maven.tree.Scope;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static java.util.Objects.requireNonNull;
import static org.openrewrite.internal.StringUtils.matchesGlob;

@EqualsAndHashCode(callSuper = false)
@Value
public class AddDependency extends ScanningRecipe<AddDependency.Accumulator> {
    // Populated by the Gradle and Maven delegates. Listed here so that getDataTableDescriptors() advertises it
    transient MavenMetadataFailures metadataFailures = new MavenMetadataFailures(this);

    @Option(displayName = "Group ID",
            description = "The first part of a dependency coordinate `com.google.guava:guava:VERSION`.",
            example = "com.google.guava")
    String groupId;

    @Option(displayName = "Artifact ID",
            description = "The second part of a dependency coordinate `com.google.guava:guava:VERSION`.",
            example = "guava")
    String artifactId;

    @Option(displayName = "Version",
            description = "An exact version number or node-style semver selector used to select the version number.",
            example = "29.x",
            required = false)
    @Nullable
    String version;

    @Option(displayName = "Version pattern",
            description = "Allows version selection to be extended beyond the original Node Semver semantics. So for example, " +
                          "setting `version` to \"25-29\" can be paired with a metadata pattern of \"-jre\" to select Guava 29.0-jre.",
            example = "-jre",
            required = false)
    @Nullable
    String versionPattern;

    @Option(displayName = "Only if using",
            description = "Used to determine if the dependency will be added and in which scope it should be placed.",
            example = "org.junit.jupiter.api.*",
            required = false)
    @Nullable
    String onlyIfUsing;

    @Option(displayName = "Classifier",
            description = "A classifier to add. Commonly used to select variants of a library.",
            example = "test",
            required = false)
    @Nullable
    String classifier;

    @Option(displayName = "Family pattern",
            description = "For Maven only, a pattern, applied to group IDs, used to determine which other dependencies should have aligned version numbers. " +
                          "Where the module declares or manages one, the dependency takes the version of the highest: the version property " +
                          "of its declaration or of the dependency management entry that manages it, when the module can read that property, " +
                          "and its resolved version otherwise. Where the dependency has no release at that version, it takes its newest " +
                          "release of the same major and minor version. With `acceptTransitive`, a transitive copy older than that version " +
                          "doesn't count, unless dependency management sets its version, so the dependency is declared at the family's " +
                          "version. Accepts `*` as a wildcard character.",
            example = "com.fasterxml.jackson*",
            required = false)
    @Nullable
    String familyPattern;

    @Option(displayName = "Extension",
            description = "For Gradle only, the extension of the dependency to add. If omitted Gradle defaults to assuming the type is \"jar\".",
            example = "jar",
            required = false)
    @Nullable
    String extension;

    @Option(displayName = "Gradle configuration",
            description = "The Gradle dependency configuration name within which to place the dependency. " +
                          "When omitted the configuration will be determined by the Maven scope parameter. " +
                          "If that parameter is also omitted, configuration will be determined based on where types " +
                          "matching `onlyIfUsing` appear in source code.",
            example = "implementation",
            required = false)
    @Nullable
    String configuration;

    @Option(displayName = "Maven scope",
            description = "The Maven scope within which to place the dependency. " +
                          "When omitted scope will be determined based on where types matching `onlyIfUsing` appear in source code.",
            example = "runtime",
            valid = {"compile", "provided", "runtime", "test"},
            required = false)
    @Nullable
    String scope;

    @Option(displayName = "Releases only",
            description = "For Maven only, whether to exclude snapshots from consideration when using a semver selector.",
            required = false)
    @Nullable
    Boolean releasesOnly;

    @Option(displayName = "Type",
            description = "For Maven only, the type of dependency to add. If omitted Maven defaults to assuming the type is \"jar\".",
            valid = {"jar", "pom", "war"},
            example = "jar",
            required = false)
    @Nullable
    String type;

    @Option(displayName = "Optional",
            description = "For Maven only, set the value of the `<optional>` tag. No `<optional>` tag will be added when this is `null`.",
            required = false)
    @Nullable
    Boolean optional;

    @Option(displayName = "Accept transitive",
            description = "For Maven only, if enabled, the dependency will not be added if it is already on the classpath as a transitive dependency. Defaults to `false`.",
            required = false)
    @Nullable
    Boolean acceptTransitive;

    @Option(displayName = "Scope from",
            description = "A glob of the dependencies, as `groupId` or `groupId:artifactId`, whose Maven scope or Gradle configuration the " +
                          "dependency takes. Where the module declares a matching dependency, the dependency is added in that " +
                          "scope or configuration rather than one determined from `onlyIfUsing`. When several match, the widest " +
                          "wins, and a scope or configuration given explicitly takes precedence.",
            example = "org.codehaus.jackson*",
            required = false)
    @Nullable
    String scopeFrom;

    public AddDependency(String groupId, String artifactId, @Nullable String version, @Nullable String versionPattern,
                         @Nullable String onlyIfUsing, @Nullable String classifier, @Nullable String familyPattern,
                         @Nullable String extension, @Nullable String configuration, @Nullable String scope,
                         @Nullable Boolean releasesOnly, @Nullable String type, @Nullable Boolean optional,
                         @Nullable Boolean acceptTransitive) {
        this(groupId, artifactId, version, versionPattern, onlyIfUsing, classifier, familyPattern, extension,
                configuration, scope, releasesOnly, type, optional, acceptTransitive, null);
    }

    @JsonCreator
    public AddDependency(String groupId, String artifactId, @Nullable String version, @Nullable String versionPattern,
                         @Nullable String onlyIfUsing, @Nullable String classifier, @Nullable String familyPattern,
                         @Nullable String extension, @Nullable String configuration, @Nullable String scope,
                         @Nullable Boolean releasesOnly, @Nullable String type, @Nullable Boolean optional,
                         @Nullable Boolean acceptTransitive, @Nullable String scopeFrom) {
        this.groupId = groupId;
        this.artifactId = artifactId;
        this.version = version;
        this.versionPattern = versionPattern;
        this.onlyIfUsing = onlyIfUsing;
        this.classifier = classifier;
        this.familyPattern = familyPattern;
        this.extension = extension;
        this.configuration = configuration;
        this.scope = scope;
        this.releasesOnly = releasesOnly;
        this.type = type;
        this.optional = optional;
        this.acceptTransitive = acceptTransitive;
        this.scopeFrom = scopeFrom;
    }

    String displayName = "Add Gradle or Maven dependency";

    String description = "For a Gradle project, add a dependency to a `build.gradle` or `build.gradle.kts` file in the correct " +
               "configuration based on where it is used. For a Maven project, add a dependency to a `pom.xml` file in the " +
               "correct scope based on where it is used.";

    @Override
    public String getInstanceNameSuffix() {
        // Null when rendering the descriptor of an unconfigured recipe
        if (groupId == null || artifactId == null) {
            return "";
        }
        if (version == null) {
            return String.format("`%s:%s`", groupId, artifactId);
        }
        return String.format("`%s:%s:%s`", groupId, artifactId, version);
    }

    @Override
    public Validated<Object> validate() {
        return super.validate()
                .and(gradleAddDep().validate())
                .and(mavenAddDep().validate());
    }

    @Override
    public Accumulator getInitialValue(ExecutionContext ctx) {
        return new Accumulator(gradleAddDep().getInitialValue(ctx), mavenAddDep().getInitialValue(ctx), new ConcurrentHashMap<>());
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Accumulator acc) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            final TreeVisitor<?, ExecutionContext> gradleAddDep = gradleAddDep().getScanner(acc.gradleAccumulator);
            final TreeVisitor<?, ExecutionContext> mavenAddDep = mavenAddDep().getScanner(acc.mavenAccumulator);

            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                gradleAddDep.visit(tree, ctx);
                mavenAddDep.visit(tree, ctx);
                if (scopeFrom != null && configuration == null && scope == null && tree instanceof SourceFile) {
                    // Read before any recipe changes the build, as one earlier in a recipe list may change the declaration
                    String scopeOrConfiguration = scopeOrConfigurationFrom((SourceFile) tree, ctx);
                    if (scopeOrConfiguration != null) {
                        acc.scopeFromByBuildFile.put(((SourceFile) tree).getSourcePath(), scopeOrConfiguration);
                    }
                }
                return tree;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Accumulator acc) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            final TreeVisitor<?, ExecutionContext> gradleAddDep = gradleAddDep().getVisitor(acc.gradleAccumulator);
            final TreeVisitor<?, ExecutionContext> mavenAddDep = mavenAddDep().getVisitor(acc.mavenAccumulator);
            final @Nullable Pattern family = familyPattern == null ? null : DependencyFamily.compile(familyPattern);

            @Override
            public boolean isAcceptable(SourceFile sourceFile, ExecutionContext ctx) {
                return gradleAddDep.isAcceptable(sourceFile, ctx) || mavenAddDep.isAcceptable(sourceFile, ctx);
            }

            @Override
            public Tree visit(Tree tree, ExecutionContext ctx) {
                if (!(tree instanceof SourceFile)) {
                    return tree;
                }
                Tree t = tree;
                if (gradleAddDep.isAcceptable((SourceFile) t, ctx)) {
                    String gradleConfiguration = configuration == null && scope == null && scopeFrom != null ?
                            scopeOrConfigurationFrom((SourceFile) t, acc, ctx) : null;
                    t = (gradleConfiguration == null ? gradleAddDep :
                            gradleVariant(gradleConfiguration).getVisitor(acc.gradleAccumulator)).visitNonNull(t, ctx);
                }
                if (mavenAddDep.isAcceptable((SourceFile) t, ctx)) {
                    MavenResolutionResult mrr = t.getMarkers().findFirst(MavenResolutionResult.class).orElse(null);
                    String mavenScope = scope == null && scopeFrom != null && mrr != null ?
                            scopeOrConfigurationFrom((SourceFile) t, acc, ctx) : null;
                    String familyVersion = family != null && mrr != null ?
                            DependencyFamily.mavenVersion(mrr, family, groupId, artifactId, (g, a) -> false, ctx) : null;
                    boolean olderTransitive = familyVersion != null && hasTransitiveOlderThan(requireNonNull(mrr), familyVersion);
                    t = (mavenScope == null && familyVersion == null ? mavenAddDep :
                            mavenVariant(mavenScope == null ? scope : mavenScope, familyVersion, olderTransitive)
                                    .getVisitor(acc.mavenAccumulator))
                            .visitNonNull(t, ctx);
                }
                return t;
            }
        };
    }

    /**
     * The scope or configuration of the declarations matching {@code scopeFrom} in a build file, as they were when
     * scanned, or as they are now when the build file declared none then.
     */
    private @Nullable String scopeOrConfigurationFrom(SourceFile buildFile, Accumulator acc, ExecutionContext ctx) {
        String scanned = acc.scopeFromByBuildFile.get(buildFile.getSourcePath());
        return scanned != null ? scanned : scopeOrConfigurationFrom(buildFile, ctx);
    }

    private @Nullable String scopeOrConfigurationFrom(SourceFile buildFile, ExecutionContext ctx) {
        if (buildFile.getMarkers().findFirst(GradleProject.class).isPresent()) {
            return gradleConfigurationFrom(buildFile, ctx);
        }
        MavenResolutionResult mrr = buildFile.getMarkers().findFirst(MavenResolutionResult.class).orElse(null);
        return mrr == null ? null : mavenScopeFrom(mrr.getPom());
    }

    /**
     * Whether the dependency arrives transitively at a version older than its family's, so that accepting that copy
     * would leave it out of line with the family.
     */
    private boolean hasTransitiveOlderThan(MavenResolutionResult mrr, String familyVersion) {
        if (!Boolean.TRUE.equals(acceptTransitive)) {
            return false;
        }
        String resolvedFamilyVersion = mrr.getPom().getValue(familyVersion);
        // A version that dependency management sets is left to it
        if (resolvedFamilyVersion == null || mrr.getPom().getManagedVersion(groupId, artifactId, type, classifier) != null) {
            return false;
        }
        for (List<ResolvedDependency> dependencies : mrr.getDependencies().values()) {
            for (ResolvedDependency d : dependencies) {
                if (d.isTransitive() && groupId.equals(d.getGroupId()) && artifactId.equals(d.getArtifactId()) &&
                    new Version(d.getVersion()).compareTo(new Version(resolvedFamilyVersion)) < 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private @Nullable String mavenScopeFrom(ResolvedPom pom) {
        Scope widest = null;
        for (org.openrewrite.maven.tree.Dependency d : pom.getRequestedDependencies()) {
            if (matchesScopeFrom(pom.getValue(d.getGroupId()), pom.getValue(d.getArtifactId()))) {
                Scope declared = Scope.fromName(pom.getValue(d.getScope()));
                if (mavenRank(declared) < mavenRank(widest)) {
                    widest = declared;
                }
            }
        }
        return widest == null ? null : widest.name().toLowerCase();
    }

    /**
     * How wide a Maven scope is, lowest first. A scope a dependency is not added in ranks last.
     */
    private static int mavenRank(@Nullable Scope s) {
        if (s == null) {
            return Integer.MAX_VALUE;
        }
        switch (s) {
            case Compile:
                return 0;
            case Provided:
                return 1;
            case Runtime:
                return 2;
            case Test:
                return 3;
            default:
                return Integer.MAX_VALUE;
        }
    }

    private @Nullable String gradleConfigurationFrom(SourceFile buildFile, ExecutionContext ctx) {
        String[] glob = scopeFromGlob();
        List<String> configurations = new ArrayList<>();
        new GradleDependency.Matcher().groupId(glob[0]).artifactId(glob[1]).asVisitor((dependency, p) -> {
            configurations.add(dependency.getConfigurationName());
            return dependency.getTree();
        }).visit(buildFile, ctx);
        String widest = null;
        for (String c : configurations) {
            if (widest == null || gradleRank(c) < gradleRank(widest)) {
                widest = c;
            }
        }
        return widest;
    }

    /**
     * How wide a Gradle configuration is, lowest first: compile and runtime classpaths, then compile classpath
     * only, then runtime classpath only, then those of other source sets, such as tests.
     */
    private static int gradleRank(String configuration) {
        switch (configuration) {
            case "api":
            case "implementation":
            case "compile":
                return 0;
            case "compileOnlyApi":
            case "compileOnly":
            case "provided":
                return 1;
            case "runtimeOnly":
            case "runtime":
                return 2;
            default:
                return 3;
        }
    }

    private boolean matchesScopeFrom(@Nullable String depGroupId, @Nullable String depArtifactId) {
        String[] glob = scopeFromGlob();
        return matchesGlob(depGroupId, glob[0]) && matchesGlob(depArtifactId, glob[1]);
    }

    private String[] scopeFromGlob() {
        String pattern = requireNonNull(scopeFrom);
        int colon = pattern.indexOf(':');
        return colon < 0 ? new String[]{pattern, "*"} :
                new String[]{pattern.substring(0, colon), pattern.substring(colon + 1)};
    }

    @Value
    public static class Accumulator {
        org.openrewrite.gradle.AddDependency.Scanned gradleAccumulator;
        org.openrewrite.maven.AddDependency.Scanned mavenAccumulator;

        /**
         * The scope or configuration {@code scopeFrom} takes in each build file, as the build file was when scanned.
         */
        Map<Path, String> scopeFromByBuildFile;
    }

    @Getter(AccessLevel.NONE)
    transient AtomicReference<org.openrewrite.gradle.AddDependency> gradleDelegate = new AtomicReference<>();

    @Getter(AccessLevel.NONE)
    transient AtomicReference<org.openrewrite.maven.AddDependency> mavenDelegate = new AtomicReference<>();

    @Getter(AccessLevel.NONE)
    transient Map<String, org.openrewrite.gradle.AddDependency> gradleVariants = new ConcurrentHashMap<>();

    @Getter(AccessLevel.NONE)
    transient Map<List<@Nullable String>, org.openrewrite.maven.AddDependency> mavenVariants = new ConcurrentHashMap<>();

    /**
     * The Gradle delegate adding to a configuration taken from {@code scopeFrom}. Its scanner records the same as
     * that of the delegate without one, so it reads that one's accumulator.
     */
    private org.openrewrite.gradle.AddDependency gradleVariant(String configurationName) {
        return gradleVariants.computeIfAbsent(configurationName, c -> new org.openrewrite.gradle.AddDependency(
                groupId, artifactId, version, versionPattern, c, onlyIfUsing, classifier, extension, familyPattern, acceptTransitive));
    }

    /**
     * The Maven delegate adding in a scope taken from {@code scopeFrom}, or at a version taken from the dependency's
     * family, declaring it even where it arrives transitively when that copy is older than the family's.
     * Its scanner records the same as that of the delegate without them, so it reads that one's accumulator.
     */
    private org.openrewrite.maven.AddDependency mavenVariant(@Nullable String mavenScope, @Nullable String familyVersion,
                                                             boolean olderTransitive) {
        return mavenVariants.computeIfAbsent(Arrays.asList(mavenScope, familyVersion, String.valueOf(olderTransitive)), k -> new org.openrewrite.maven.AddDependency(
                groupId, artifactId,
                familyVersion != null ? familyVersion : version != null ? version : "latest.release",
                familyVersion != null ? null : versionPattern,
                mavenScope, releasesOnly, onlyIfUsing, type, classifier, optional,
                familyVersion != null ? null : familyPattern, olderTransitive ? Boolean.FALSE : acceptTransitive));
    }

    private org.openrewrite.gradle.AddDependency gradleAddDep() {
        org.openrewrite.gradle.AddDependency recipe = gradleDelegate.get();
        if (recipe == null) {
            String configurationName = null;
            if (configuration != null) {
                configurationName = configuration;
            } else if (scope != null) {
                configurationName = Scope.asConsumableGradleConfigurationName(Scope.fromName(scope));
            }
            recipe = new org.openrewrite.gradle.AddDependency(groupId, artifactId, version, versionPattern,
                    configurationName, onlyIfUsing, classifier, extension, familyPattern, acceptTransitive);
            gradleDelegate.set(recipe);
        }
        return recipe;
    }

    private org.openrewrite.maven.AddDependency mavenAddDep() {
        org.openrewrite.maven.AddDependency recipe = mavenDelegate.get();
        if (recipe == null) {
            recipe = new org.openrewrite.maven.AddDependency(groupId, artifactId, version != null ? version : "latest.release",
                    versionPattern, scope, releasesOnly, onlyIfUsing, type, classifier, optional, familyPattern,
                    acceptTransitive);
            mavenDelegate.set(recipe);
        }
        return recipe;
    }
}
