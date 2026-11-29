/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.codehaus.mojo.license.download;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.model.Model;
import org.apache.maven.model.building.ModelBuildingException;
import org.apache.maven.project.MavenProject;
import org.codehaus.mojo.license.api.ArtifactFilters;
import org.codehaus.mojo.license.api.MavenProjectDependenciesConfigurator;
import org.codehaus.mojo.license.api.ResolvedProjectDependencies;
import org.codehaus.mojo.license.api.ResolverProjectBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * UT for the errors {@link LicensedArtifactResolver} records when a dependency POM cannot be read.
 */
class LicensedArtifactResolverTest {

    @Test
    void unresolvablePomIsReportedToTheCaller() throws Exception {
        ResolverProjectBuilder projectBuilder = mock(ResolverProjectBuilder.class);
        MavenProject stub = new MavenProject();
        stub.setArtifact(artifact());
        stub.setContextValue(ResolverProjectBuilder.STUB_ERROR_KEY, "POM not found");
        when(projectBuilder.build(any(Artifact.class), anyList())).thenReturn(stub);

        assertTrue(errorOf(load(projectBuilder)).contains("POM not found"));
    }

    @Test
    void unbuildablePomIsReportedToTheCaller() throws Exception {
        ResolverProjectBuilder projectBuilder = mock(ResolverProjectBuilder.class);
        when(projectBuilder.build(any(Artifact.class), anyList()))
                .thenThrow(new ModelBuildingException(new Model(), "org.test:dependency:1.0", Collections.emptyList()));

        assertTrue(errorOf(load(projectBuilder)).contains("Could not create effective POM"));
    }

    private static String errorOf(Map<String, LicensedArtifact> result) {
        LicensedArtifact artifact = result.get("org.test--dependency--1.0");
        return String.join(" ", artifact.getErrorMessages());
    }

    private static Map<String, LicensedArtifact> load(ResolverProjectBuilder projectBuilder) throws Exception {
        ArtifactFilters filters = mock(ArtifactFilters.class);
        when(filters.isIncluded(any(Artifact.class))).thenReturn(true);
        MavenProjectDependenciesConfigurator configuration = mock(MavenProjectDependenciesConfigurator.class);
        when(configuration.getArtifactFilters()).thenReturn(filters);
        when(configuration.isIncludeTransitiveDependencies()).thenReturn(false);

        LicensedArtifactResolver resolver = new LicensedArtifactResolver();
        Field field = LicensedArtifactResolver.class.getDeclaredField("projectBuilder");
        field.setAccessible(true);
        field.set(resolver, projectBuilder);

        Artifact dependency = artifact();
        Map<String, LicensedArtifact> result = new HashMap<>();
        resolver.loadProjectDependencies(
                new ResolvedProjectDependencies(Collections.singleton(dependency), Collections.singleton(dependency)),
                configuration,
                Collections.emptyList(),
                result,
                false,
                Collections.emptyList());
        return result;
    }

    private static Artifact artifact() {
        return new DefaultArtifact(
                "org.test", "dependency", "1.0", "compile", "jar", null, new DefaultArtifactHandler("jar"));
    }
}
