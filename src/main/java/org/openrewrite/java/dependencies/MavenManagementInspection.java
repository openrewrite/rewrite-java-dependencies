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

import org.jspecify.annotations.Nullable;
import org.openrewrite.ExecutionContext;
import org.openrewrite.java.dependencies.table.DependencyManagementDiagnostics;
import org.openrewrite.maven.MavenDownloadingException;
import org.openrewrite.maven.internal.MavenPomDownloader;
import org.openrewrite.maven.tree.*;
import org.openrewrite.xml.XmlIsoVisitor;
import org.openrewrite.xml.XPathMatcher;
import org.openrewrite.xml.tree.Xml;

import java.util.ArrayList;
import java.util.List;

import static java.util.Collections.emptyList;
import static org.openrewrite.java.dependencies.table.DependencyManagementDiagnostics.Reason.*;

final class MavenManagementInspection extends XmlIsoVisitor<ExecutionContext> {
    private static final XPathMatcher DIRECT = new XPathMatcher("/project/dependencies/dependency");
    private static final XPathMatcher MANAGED = new XPathMatcher("/project/dependencyManagement/dependencies/dependency");
    private final ManagementInspectionSupport support;
    private @Nullable ResolvedPom model;
    private String path = "";
    private List<MavenRepository> repositories = emptyList();

    MavenManagementInspection(DependencyManagementDiagnostics table, @Nullable String group, @Nullable String artifact) {
        support = new ManagementInspectionSupport(table, group, artifact);
    }

    @Override
    public Xml.Document visitDocument(Xml.Document document, ExecutionContext ctx) {
        path = document.getSourcePath().toString();
        model = document.getMarkers().findFirst(MavenResolutionResult.class).map(MavenResolutionResult::getPom).orElse(null);
        if (model != null) {
            repositories = model.getRepositories();
        } else {
            repositories = new ArrayList<>();
            document.getRoot().getChild("repositories").ifPresent(declared -> {
                for (Xml.Tag repository : declared.getChildren("repository")) {
                    String url = repository.getChildValue("url").orElse(null);
                    if (url != null && !url.contains("${")) {
                        repositories.add(MavenRepository.builder()
                                .id(repository.getChildValue("id").orElse("inspection"))
                                .uri(url)
                                .releases(repository.getChild("releases").flatMap(policy -> policy.getChildValue("enabled")).orElse("true"))
                                .snapshots(repository.getChild("snapshots").flatMap(policy -> policy.getChildValue("enabled")).orElse("true"))
                                .build());
                    }
                }
            });
        }
        return super.visitDocument(document, ctx);
    }

    @Override
    public Xml.Tag visitTag(Xml.Tag tag, ExecutionContext ctx) {
        if (!DIRECT.matches(getCursor()) && !MANAGED.matches(getCursor())) {
            return super.visitTag(tag, ctx);
        }
        String group = value(tag, "groupId");
        String artifact = value(tag, "artifactId");
        String declared = tag.getChildValue("version").orElse(null);
        if (group == null || artifact == null) {
            return tag;
        }
        String coordinate = group + ":" + artifact;
        if (MANAGED.matches(getCursor())) {
            if ("import".equals(value(tag, "scope")) && "pom".equals(value(tag, "type")) && support.matches(group, artifact)) {
                String version = value(tag, "version");
                GroupArtifactVersion bom = new GroupArtifactVersion(group, artifact, version);
                if (ManagementInspectionSupport.literal(version)) {
                    try {
                        MavenPomDownloader downloader = new MavenPomDownloader(ctx);
                        downloader.download(bom, null, model, repositories)
                                .resolve(emptyList(), downloader, repositories, ctx);
                    } catch (MavenDownloadingException e) {
                        support.row(ctx, path, null, BOM_UNRESOLVABLE, null, null, bom.toString(), null,
                                "Could not resolve imported BOM POM dependency " + e.getFailedOn() + ". Check the import and repositories.");
                    }
                }
            }
            return tag;
        }
        if (model == null) {
            return tag; // No effective management or active-profile evidence.
        }
        ResolvedManagedDependency managed = model.getManagedDependency(group, artifact,
                value(tag, "type"), value(tag, "classifier"));
        String bom = managed == null || managed.getBomGav() == null ? null : managed.getBomGav().toString();
        boolean scoped = support.matches(group, artifact) || managed != null && managed.getBomGav() != null &&
                support.matches(managed.getBomGav().getGroupId(), managed.getBomGav().getArtifactId());
        if (scoped && declared == null && (managed == null || managed.getVersion() == null) &&
            !"system".equals(value(tag, "scope"))) {
            support.row(ctx, path, null, VERSIONLESS_WITHOUT_MANAGEMENT, coordinate, null, null, null,
                    "This current versionless declaration has no version in effective Maven dependency management. " +
                    "Declare a version or supply management; no historical cause is established.");
        } else if (scoped && bom != null && ManagementInspectionSupport.below(declared, managed.getVersion())) {
            support.row(ctx, path, null, PIN_BELOW_BOM, coordinate, declared, bom, managed.getVersion(),
                    "The direct literal version is below the effective BOM-managed version. Review whether it should follow the BOM.");
        }
        return tag;
    }

    private @Nullable String value(Xml.Tag tag, String name) {
        String value = tag.getChildValue(name).orElse(null);
        return value == null || model == null ? value : model.getValue(value);
    }
}
