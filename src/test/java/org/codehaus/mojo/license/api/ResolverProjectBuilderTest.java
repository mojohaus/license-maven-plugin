package org.codehaus.mojo.license.api;

/*
 * #%L
 * License Maven Plugin
 * %%
 * Copyright (C) 2026 MojoHaus
 * %%
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Lesser Public License for more details.
 *
 * You should have received a copy of the GNU General Lesser Public
 * License along with this program.  If not, see
 * <http://www.gnu.org/licenses/lgpl-3.0.html>.
 * #L%
 */

import javax.inject.Provider;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.model.Repository;
import org.apache.maven.model.building.ModelBuilder;
import org.apache.maven.model.building.ModelBuildingException;
import org.apache.maven.model.building.ModelBuildingRequest;
import org.apache.maven.model.building.ModelBuildingResult;
import org.apache.maven.model.building.ModelProblem;
import org.apache.maven.model.resolution.ModelResolver;
import org.apache.maven.model.resolution.UnresolvableModelException;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.repository.RepositoryPolicy;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.resolution.VersionRangeRequest;
import org.eclipse.aether.resolution.VersionRangeResult;
import org.eclipse.aether.util.version.GenericVersionScheme;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ResolverProjectBuilderTest {

    private static final RemoteRepository CENTRAL =
            new RemoteRepository.Builder("central", "default", "https://repo.maven.apache.org/maven2").build();

    private final RepositorySystem repositorySystem = mock(RepositorySystem.class);

    private final ModelBuilder modelBuilder = mock(ModelBuilder.class);

    /** Repository URLs of each POM request, copied when the request is made. */
    private final Map<String, List<String>> requestedFrom = new HashMap<>();

    private final RepositorySystemSession repositorySession = mock(RepositorySystemSession.class);

    private ResolverProjectBuilder builder;

    @BeforeEach
    void setUp() throws Exception {
        MavenSession mavenSession = mock(MavenSession.class);
        when(mavenSession.getRepositorySession()).thenReturn(repositorySession);
        Provider<MavenSession> sessionProvider = () -> mavenSession;

        builder = new ResolverProjectBuilder();
        inject(builder, "repositorySystem", repositorySystem);
        inject(builder, "modelBuilder", modelBuilder);
        inject(builder, "mavenSessionProvider", sessionProvider);

        when(repositorySystem.resolveArtifact(any(), any())).thenAnswer(invocation -> {
            ArtifactRequest request = invocation.getArgument(1);
            requestedFrom.put(request.getArtifact().getArtifactId(), urls(request));
            ArtifactResult result = new ArtifactResult(request);
            result.setArtifact(request.getArtifact().setFile(new File("target/test.pom")));
            return result;
        });
        // no mirrors, proxies or authentication configured
        when(repositorySystem.newResolutionRepositories(any(), anyList()))
                .thenAnswer(invocation -> new ArrayList<>(invocation.<List<RemoteRepository>>getArgument(1)));
    }

    @Test
    void repositoryConversionKeepsIdUrlAndPolicies() {
        org.apache.maven.model.RepositoryPolicy releases = new org.apache.maven.model.RepositoryPolicy();
        releases.setUpdatePolicy("never");
        releases.setChecksumPolicy("fail");
        org.apache.maven.model.RepositoryPolicy snapshots = new org.apache.maven.model.RepositoryPolicy();
        snapshots.setEnabled(false);

        Repository repository = repository("acme", "https://repo.example.com/maven");
        repository.setReleases(releases);
        repository.setSnapshots(snapshots);

        RemoteRepository remote = ResolverProjectBuilder.toRemoteRepository(repository);

        assertEquals("acme", remote.getId());
        assertEquals("default", remote.getContentType());
        assertEquals("https://repo.example.com/maven", remote.getUrl());
        RepositoryPolicy releasePolicy = remote.getPolicy(false);
        assertTrue(releasePolicy.isEnabled());
        assertEquals("never", releasePolicy.getUpdatePolicy());
        assertEquals("fail", releasePolicy.getChecksumPolicy());
        RepositoryPolicy snapshotPolicy = remote.getPolicy(true);
        assertFalse(snapshotPolicy.isEnabled());
        assertEquals(RepositoryPolicy.UPDATE_POLICY_DAILY, snapshotPolicy.getUpdatePolicy());
        assertEquals(RepositoryPolicy.CHECKSUM_POLICY_WARN, snapshotPolicy.getChecksumPolicy());
    }

    @Test
    void unresolvablePomGivesStubWithDependencyCoordinates() throws Exception {
        doThrow(new ArtifactResolutionException(Collections.<ArtifactResult>emptyList(), "POM not found"))
                .when(repositorySystem)
                .resolveArtifact(any(), any());

        MavenProject project = builder.build(artifact(), Collections.singletonList(CENTRAL));

        assertEquals("com.example", project.getArtifact().getGroupId());
        assertEquals("lib", project.getArtifact().getArtifactId());
        assertEquals("1.0", project.getArtifact().getVersion());
        assertTrue(project.getLicenses().isEmpty());
        assertEquals("POM not found", ResolverProjectBuilder.stubError(project));
        verify(modelBuilder, never()).build(any(ModelBuildingRequest.class));
    }

    @Test
    void builtProjectHasNoStubError() throws Exception {
        ModelBuildingResult result = mock(ModelBuildingResult.class);
        when(result.getEffectiveModel()).thenReturn(new Model());
        when(modelBuilder.build(any(ModelBuildingRequest.class))).thenReturn(result);

        MavenProject project = builder.build(artifact(), Collections.singletonList(CENTRAL));

        assertNull(ResolverProjectBuilder.stubError(project));
    }

    @Test
    void unbuildablePomIsReportedToTheCaller() throws Exception {
        ModelBuildingException failure =
                new ModelBuildingException(new Model(), "com.example:lib:1.0", Collections.<ModelProblem>emptyList());
        when(modelBuilder.build(any(ModelBuildingRequest.class))).thenThrow(failure);

        ModelBuildingException thrown = assertThrows(
                ModelBuildingException.class, () -> builder.build(artifact(), Collections.singletonList(CENTRAL)));
        assertSame(failure, thrown);
    }

    @Test
    void parentVersionRangeResolvesToHighestVersion() throws Exception {
        when(repositorySystem.resolveVersionRange(any(), any())).thenReturn(versions("1.0", "1.5"));
        Parent parent = new Parent();
        parent.setGroupId("com.example");
        parent.setArtifactId("parent");
        parent.setVersion("[1.0,2.0)");
        whenBuilding(resolver -> resolver.resolveModel(parent));

        builder.build(artifact(), Collections.singletonList(CENTRAL));

        assertEquals("1.5", parent.getVersion());
        ArgumentCaptor<VersionRangeRequest> request = ArgumentCaptor.forClass(VersionRangeRequest.class);
        verify(repositorySystem).resolveVersionRange(any(), request.capture());
        assertEquals("[1.0,2.0)", request.getValue().getArtifact().getVersion());
        assertEquals(Collections.singletonList(CENTRAL), request.getValue().getRepositories());
    }

    @Test
    void versionRangeWithoutMatchIsUnresolvable() throws Exception {
        when(repositorySystem.resolveVersionRange(any(), any())).thenReturn(versions());
        Parent parent = new Parent();
        parent.setGroupId("com.example");
        parent.setArtifactId("parent");
        parent.setVersion("[3.0,4.0)");
        List<Exception> failures = new ArrayList<>();
        whenBuilding(resolver -> {
            try {
                resolver.resolveModel(parent);
            } catch (UnresolvableModelException e) {
                failures.add(e);
            }
        });

        builder.build(artifact(), Collections.singletonList(CENTRAL));

        assertEquals(1, failures.size());
        assertTrue(
                failures.get(0).getMessage().contains("[3.0,4.0)"),
                failures.get(0).getMessage());
    }

    @Test
    void addRepositoryReplacesKnownRepositoryOnlyWhenAsked() throws Exception {
        Repository mirror = repository("central", "https://mirror.example.com/maven");
        Repository extra = repository("extra", "https://extra.example.com/maven");
        whenBuilding(resolver -> {
            resolver.addRepository(mirror, false);
            resolver.addRepository(extra, false);
            resolver.resolveModel("com.example", "kept", "1.0");
            resolver.addRepository(mirror, true);
            resolver.resolveModel("com.example", "replaced", "1.0");
        });

        builder.build(artifact(), Collections.singletonList(CENTRAL));

        assertEquals(
                Arrays.asList("https://repo.maven.apache.org/maven2", "https://extra.example.com/maven"),
                requestedFrom.get("kept"));
        assertEquals(
                Arrays.asList("https://extra.example.com/maven", "https://mirror.example.com/maven"),
                requestedFrom.get("replaced"));
    }

    @Test
    void pomRepositoriesGoThroughTheSettings() {
        RemoteRepository mirror = mirrorOf("extra");
        when(repositorySystem.newResolutionRepositories(any(), anyList()))
                .thenReturn(Collections.singletonList(mirror));

        List<RemoteRepository> repositories = builder.toResolutionRepositories(
                Collections.singletonList(repository("extra", "https://extra.example.com/maven")));

        assertEquals(Collections.singletonList(mirror), repositories);
        ArgumentCaptor<List<RemoteRepository>> requested = ArgumentCaptor.forClass(List.class);
        verify(repositorySystem).newResolutionRepositories(same(repositorySession), requested.capture());
        assertEquals(1, requested.getValue().size());
        assertEquals("extra", requested.getValue().get(0).getId());
        assertEquals(
                "https://extra.example.com/maven", requested.getValue().get(0).getUrl());
    }

    @Test
    void pomRepositoryWithInvalidUrlIsIgnored() {
        List<RemoteRepository> repositories = builder.toResolutionRepositories(
                Collections.singletonList(repository("bad", "${distMgmtSnapshotsUrl}")));

        assertTrue(repositories.isEmpty());
        verify(repositorySystem, never()).newResolutionRepositories(any(), anyList());
    }

    @Test
    void settingsRejectionFallsBackToTheRawRepositories() {
        when(repositorySystem.newResolutionRepositories(any(), anyList()))
                .thenThrow(new IllegalArgumentException("Invalid RemoteRepositories"));
        Repository declared = repository("extra", "https://extra.example.com/maven");

        List<RemoteRepository> repositories = builder.toResolutionRepositories(Collections.singletonList(declared));

        assertEquals(Collections.singletonList(ResolverProjectBuilder.toRemoteRepository(declared)), repositories);
    }

    @Test
    void parentIsResolvedThroughTheMirrorOfARepositoryDeclaredInThePom() throws Exception {
        RemoteRepository mirror = mirrorOf("extra");
        when(repositorySystem.newResolutionRepositories(any(), anyList()))
                .thenReturn(Collections.singletonList(mirror));
        whenBuilding(resolver -> {
            resolver.addRepository(repository("extra", "https://extra.example.com/maven"));
            resolver.resolveModel("com.example", "parent", "1.0");
        });

        builder.build(artifact(), Collections.singletonList(CENTRAL));

        assertEquals(
                Arrays.asList("https://repo.maven.apache.org/maven2", "https://mirror.example.com/maven"),
                requestedFrom.get("parent"));
    }

    @Test
    void repositoriesBehindOneMirrorAreMirroredTogether() throws Exception {
        List<List<String>> mirrored = new ArrayList<>();
        when(repositorySystem.newResolutionRepositories(any(), anyList())).thenAnswer(invocation -> {
            List<String> ids = new ArrayList<>();
            for (RemoteRepository repository : invocation.<List<RemoteRepository>>getArgument(1)) {
                ids.add(repository.getId());
            }
            mirrored.add(ids);
            return Collections.singletonList(mirrorOf("first"));
        });
        whenBuilding(resolver -> {
            resolver.addRepository(repository("first", "https://first.example.com/maven"));
            resolver.addRepository(repository("second", "https://second.example.com/maven"));
            resolver.resolveModel("com.example", "parent", "1.0");
        });

        builder.build(artifact(), Collections.singletonList(CENTRAL));

        // the second repository is not dropped because its mirror is already known
        assertEquals(Arrays.asList("first", "second"), mirrored.get(mirrored.size() - 1));
        assertEquals(
                Arrays.asList("https://repo.maven.apache.org/maven2", "https://mirror.example.com/maven"),
                requestedFrom.get("parent"));
    }

    @Test
    void ancestorRepositoriesGoThroughTheSettings() {
        RemoteRepository mirror = mirrorOf("extra");
        when(repositorySystem.newResolutionRepositories(any(), anyList()))
                .thenReturn(Collections.singletonList(mirror));

        Model model = new Model();
        model.addRepository(repository("extra", "https://extra.example.com/maven"));
        MavenProject ancestor = new MavenProject(model);
        Artifact artifact = artifact();
        artifact.setDependencyTrail(Arrays.asList("project", "ancestor", "com.example:lib:1.0"));
        Map<String, MavenProject> builtProjects = new HashMap<>();
        builtProjects.put("ancestor", ancestor);

        List<RemoteRepository> repositories =
                builder.repositoriesFor(artifact, Collections.singletonList(CENTRAL), builtProjects);

        assertEquals(Arrays.asList(CENTRAL, mirror), repositories);
        ArgumentCaptor<List<RemoteRepository>> requested = ArgumentCaptor.forClass(List.class);
        verify(repositorySystem).newResolutionRepositories(same(repositorySession), requested.capture());
        assertEquals(1, requested.getValue().size());
        assertEquals("extra", requested.getValue().get(0).getId());
    }

    private static RemoteRepository mirrorOf(String id) {
        return new RemoteRepository.Builder("mirror", "default", "https://mirror.example.com/maven")
                .setMirroredRepositories(Collections.singletonList(
                        new RemoteRepository.Builder(id, "default", "https://" + id + ".example.com/maven").build()))
                .build();
    }

    private interface ResolverCalls {
        void run(ModelResolver resolver) throws Exception;
    }

    private void whenBuilding(ResolverCalls calls) throws Exception {
        ModelBuildingResult result = mock(ModelBuildingResult.class);
        when(result.getEffectiveModel()).thenReturn(new Model());
        when(modelBuilder.build(any(ModelBuildingRequest.class))).thenAnswer(invocation -> {
            ModelBuildingRequest request = invocation.getArgument(0);
            calls.run(request.getModelResolver());
            return result;
        });
    }

    private static VersionRangeResult versions(String... versions) throws Exception {
        GenericVersionScheme scheme = new GenericVersionScheme();
        VersionRangeResult result = new VersionRangeResult(new VersionRangeRequest());
        for (String version : versions) {
            result.addVersion(scheme.parseVersion(version));
        }
        return result;
    }

    private static List<String> urls(ArtifactRequest request) {
        List<String> urls = new ArrayList<>();
        for (RemoteRepository repository : request.getRepositories()) {
            urls.add(repository.getUrl());
        }
        return urls;
    }

    private static Repository repository(String id, String url) {
        Repository repository = new Repository();
        repository.setId(id);
        repository.setUrl(url);
        return repository;
    }

    private static Artifact artifact() {
        return new DefaultArtifact(
                "com.example", "lib", "1.0", "compile", "jar", null, new DefaultArtifactHandler("jar"));
    }

    private static void inject(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
