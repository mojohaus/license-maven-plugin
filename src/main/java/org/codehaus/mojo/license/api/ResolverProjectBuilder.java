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

import javax.inject.Inject;
import javax.inject.Named;
import javax.inject.Provider;
import javax.inject.Singleton;

import java.io.File;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Parent;
import org.apache.maven.model.Repository;
import org.apache.maven.model.building.DefaultModelBuildingRequest;
import org.apache.maven.model.building.FileModelSource;
import org.apache.maven.model.building.ModelBuilder;
import org.apache.maven.model.building.ModelBuildingException;
import org.apache.maven.model.building.ModelBuildingRequest;
import org.apache.maven.model.building.ModelSource2;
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
import org.eclipse.aether.resolution.VersionRangeResolutionException;
import org.eclipse.aether.resolution.VersionRangeResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds a {@link MavenProject} for a dependency from its POM using Resolver, so no legacy
 * {@code ArtifactRepository} is needed to read dependency licenses.
 */
@Named
@Singleton
public class ResolverProjectBuilder {
    private static final Logger LOG = LoggerFactory.getLogger(ResolverProjectBuilder.class);

    private static final String CONTEXT = "license-maven-plugin";

    /**
     * Context key under which a stub project records why its POM could not be resolved.
     */
    public static final String STUB_ERROR_KEY = ResolverProjectBuilder.class.getName() + ".stubError";

    @Inject
    private RepositorySystem repositorySystem;

    @Inject
    private ModelBuilder modelBuilder;

    @Inject
    private Provider<MavenSession> mavenSessionProvider;

    /**
     * Builds the effective project for a dependency artifact. When the POM cannot be resolved, a stub carrying the
     * dependency coordinates is returned, matching the old {@code allowStubModel} behaviour. A POM that resolves but
     * cannot be built is reported to the caller.
     *
     * @param artifact     the dependency artifact
     * @param repositories the repositories to resolve the POM and its parents from
     * @return the dependency project, never {@code null}
     * @throws ModelBuildingException if the POM or one of its parents cannot be built into an effective model
     */
    public MavenProject build(Artifact artifact, List<RemoteRepository> repositories) throws ModelBuildingException {
        try {
            RepositorySystemSession session = mavenSessionProvider.get().getRepositorySession();
            File pomFile = resolvePom(newPomArtifact(artifact), repositories, session);

            DefaultModelBuildingRequest request = new DefaultModelBuildingRequest()
                    .setModelSource(new FileModelSource(pomFile))
                    .setValidationLevel(ModelBuildingRequest.VALIDATION_LEVEL_MINIMAL)
                    .setProcessPlugins(false)
                    .setSystemProperties(properties(session.getSystemProperties()))
                    .setUserProperties(properties(session.getUserProperties()))
                    .setModelResolver(new ResolverModelResolver(repositories));
            MavenProject project = new MavenProject(modelBuilder.build(request).getEffectiveModel());
            project.setFile(pomFile);
            project.setArtifact(newArtifact(artifact));
            return project;
        } catch (ArtifactResolutionException e) {
            LOG.debug("Unable to resolve the POM of {}", artifact.getId(), e);
            MavenProject stub = stub(artifact);
            stub.setContextValue(STUB_ERROR_KEY, e.getMessage());
            return stub;
        }
    }

    /**
     * Returns why a project is a stub because its POM could not be resolved, or {@code null} if it was built from a
     * POM.
     */
    public static String stubError(MavenProject project) {
        Object value = project.getContextValue(STUB_ERROR_KEY);
        return value instanceof String ? (String) value : null;
    }

    /**
     * Converts a repository declared in a POM to its Resolver counterpart, so repositories declared by ancestor POMs
     * can be handed to Resolver.
     *
     * @param repository the POM repository
     * @return the equivalent remote repository
     */
    public static RemoteRepository toRemoteRepository(Repository repository) {
        RemoteRepository.Builder builder =
                new RemoteRepository.Builder(repository.getId(), "default", repository.getUrl());
        org.apache.maven.model.RepositoryPolicy releases = repository.getReleases();
        if (releases != null) {
            builder.setReleasePolicy(toPolicy(releases));
        }
        org.apache.maven.model.RepositoryPolicy snapshots = repository.getSnapshots();
        if (snapshots != null) {
            builder.setSnapshotPolicy(toPolicy(snapshots));
        }
        return builder.build();
    }

    /**
     * Converts repositories declared in POMs to the repositories to resolve from, applying the mirrors, proxies and
     * authentication of the settings as Maven does for the repositories of a project.
     *
     * @param repositories the POM repositories
     * @return the repositories to resolve from, in the same order
     */
    public List<RemoteRepository> toResolutionRepositories(List<Repository> repositories) {
        if (repositories.isEmpty()) {
            return Collections.emptyList();
        }
        List<RemoteRepository> remote = new ArrayList<>(repositories.size());
        for (Repository repository : repositories) {
            RemoteRepository converted = toRemoteRepository(repository);
            String url = converted.getUrl();
            if (url == null || url.isEmpty()) {
                LOG.debug("Ignoring repository '{}' without a URL", converted.getId());
                continue;
            }
            try {
                new URI(url);
            } catch (URISyntaxException e) {
                // a POM can leave a property such as ${distMgmtSnapshotsUrl} uninterpolated; Resolver 2 rejects it
                LOG.debug("Ignoring repository '{}' with invalid URL '{}'", converted.getId(), url, e);
                continue;
            }
            remote.add(converted);
        }
        if (remote.isEmpty()) {
            return Collections.emptyList();
        }
        try {
            return repositorySystem.newResolutionRepositories(
                    mavenSessionProvider.get().getRepositorySession(), remote);
        } catch (IllegalArgumentException e) {
            // other malformed repositories must not prevent the POM from being read
            LOG.debug("Ignoring repositories rejected by Resolver: {}", remote, e);
            return remote;
        }
    }

    /**
     * Returns the repositories to read the POM of an artifact from: the project repositories plus the repositories
     * declared by the POMs on its dependency trail, with the settings applied to the latter.
     *
     * @param artifact           the dependency artifact
     * @param remoteRepositories the project repositories
     * @param builtProjects      the projects built so far, by artifact id
     * @return the repositories to resolve the POM from
     */
    public List<RemoteRepository> repositoriesFor(
            Artifact artifact, List<RemoteRepository> remoteRepositories, Map<String, MavenProject> builtProjects) {
        Map<String, Repository> declared = new LinkedHashMap<>();
        List<String> trail = artifact.getDependencyTrail();
        if (trail != null) {
            // the first element of the trail is the project itself, the last one the artifact
            for (int i = 1; i < trail.size() - 1; i++) {
                MavenProject ancestor = builtProjects.get(trail.get(i));
                if (ancestor != null && ancestor.getModel() != null) {
                    for (Repository repository : ancestor.getModel().getRepositories()) {
                        declared.putIfAbsent(repository.getId(), repository);
                    }
                }
            }
        }
        Map<String, RemoteRepository> repositories = new LinkedHashMap<>();
        addRepositories(repositories, remoteRepositories);
        addRepositories(repositories, toResolutionRepositories(new ArrayList<>(declared.values())));
        return new ArrayList<>(repositories.values());
    }

    private static void addRepositories(Map<String, RemoteRepository> target, List<RemoteRepository> repositories) {
        if (repositories != null) {
            for (RemoteRepository repository : repositories) {
                target.putIfAbsent(repository.getId(), repository);
            }
        }
    }

    private static RepositoryPolicy toPolicy(org.apache.maven.model.RepositoryPolicy policy) {
        String updatePolicy = policy.getUpdatePolicy();
        String checksumPolicy = policy.getChecksumPolicy();
        return new RepositoryPolicy(
                policy.isEnabled(),
                updatePolicy == null || updatePolicy.isEmpty() ? RepositoryPolicy.UPDATE_POLICY_DAILY : updatePolicy,
                checksumPolicy == null || checksumPolicy.isEmpty()
                        ? RepositoryPolicy.CHECKSUM_POLICY_WARN
                        : checksumPolicy);
    }

    private static org.eclipse.aether.artifact.Artifact newPomArtifact(Artifact artifact) {
        return new org.eclipse.aether.artifact.DefaultArtifact(
                artifact.getGroupId(), artifact.getArtifactId(), "", "pom", artifact.getVersion());
    }

    private File resolvePom(
            org.eclipse.aether.artifact.Artifact artifact,
            List<RemoteRepository> repositories,
            RepositorySystemSession session)
            throws ArtifactResolutionException {
        ArtifactRequest request = new ArtifactRequest(artifact, repositories, CONTEXT);
        ArtifactResult result = repositorySystem.resolveArtifact(session, request);
        return result.getArtifact().getFile();
    }

    private static Properties properties(java.util.Map<String, String> source) {
        Properties properties = new Properties();
        properties.putAll(source);
        return properties;
    }

    private static Artifact newArtifact(Artifact artifact) {
        DefaultArtifactHandler handler = new DefaultArtifactHandler(artifact.getType());
        Artifact result = new DefaultArtifact(
                artifact.getGroupId(),
                artifact.getArtifactId(),
                artifact.getVersion(),
                artifact.getScope(),
                artifact.getType(),
                artifact.getClassifier(),
                handler);
        result.setFile(artifact.getFile());
        return result;
    }

    private static MavenProject stub(Artifact artifact) {
        MavenProject project = new MavenProject();
        project.setArtifact(newArtifact(artifact));
        return project;
    }

    /**
     * Resolves parent and dependency POMs from the same repositories as the dependency itself, plus the repositories
     * its POMs declare. Like Maven, it tracks repositories by the id the POM gives them, and applies the settings to
     * all declared repositories at once, so several repositories behind one mirror merge into that mirror.
     */
    private final class ResolverModelResolver implements ModelResolver {
        private final List<RemoteRepository> external;

        private final Map<String, Repository> declared;

        private final Set<String> ids;

        private List<RemoteRepository> repositories;

        private ResolverModelResolver(List<RemoteRepository> repositories) {
            this.external = new ArrayList<>(repositories);
            this.declared = new LinkedHashMap<>();
            this.ids = new HashSet<>();
            for (RemoteRepository repository : repositories) {
                ids.add(repository.getId());
            }
            this.repositories = new ArrayList<>(repositories);
        }

        private ResolverModelResolver(ResolverModelResolver original) {
            this.external = new ArrayList<>(original.external);
            this.declared = new LinkedHashMap<>(original.declared);
            this.ids = new HashSet<>(original.ids);
            this.repositories = new ArrayList<>(original.repositories);
        }

        @Override
        public ModelSource2 resolveModel(String groupId, String artifactId, String version)
                throws UnresolvableModelException {
            try {
                org.eclipse.aether.artifact.Artifact pom =
                        new org.eclipse.aether.artifact.DefaultArtifact(groupId, artifactId, "", "pom", version);
                return new FileModelSource(
                        resolvePom(pom, repositories, mavenSessionProvider.get().getRepositorySession()));
            } catch (ArtifactResolutionException e) {
                throw new UnresolvableModelException(e.getMessage(), groupId, artifactId, version, e);
            }
        }

        @Override
        public ModelSource2 resolveModel(Parent parent) throws UnresolvableModelException {
            parent.setVersion(resolveVersion(parent.getGroupId(), parent.getArtifactId(), parent.getVersion()));
            return resolveModel(parent.getGroupId(), parent.getArtifactId(), parent.getVersion());
        }

        @Override
        public ModelSource2 resolveModel(Dependency dependency) throws UnresolvableModelException {
            dependency.setVersion(
                    resolveVersion(dependency.getGroupId(), dependency.getArtifactId(), dependency.getVersion()));
            return resolveModel(dependency.getGroupId(), dependency.getArtifactId(), dependency.getVersion());
        }

        @Override
        public void addRepository(Repository repository) {
            addRepository(repository, false);
        }

        @Override
        public void addRepository(Repository repository, boolean replace) {
            String id = repository.getId();
            if (!ids.add(id)) {
                if (!replace) {
                    return;
                }
                external.removeIf(existing -> existing.getId().equals(id));
                declared.remove(id);
            }
            declared.put(id, repository);

            Map<String, RemoteRepository> merged = new LinkedHashMap<>();
            for (RemoteRepository remote : external) {
                merged.putIfAbsent(remote.getId(), remote);
            }
            for (RemoteRepository remote : toResolutionRepositories(new ArrayList<>(declared.values()))) {
                merged.putIfAbsent(remote.getId(), remote);
            }
            repositories = new ArrayList<>(merged.values());
        }

        @Override
        public ModelResolver newCopy() {
            return new ResolverModelResolver(this);
        }

        private String resolveVersion(String groupId, String artifactId, String version)
                throws UnresolvableModelException {
            org.eclipse.aether.artifact.Artifact artifact =
                    new org.eclipse.aether.artifact.DefaultArtifact(groupId, artifactId, "", "pom", version);
            VersionRangeRequest request = new VersionRangeRequest(artifact, repositories, CONTEXT);
            try {
                VersionRangeResult result = repositorySystem.resolveVersionRange(
                        mavenSessionProvider.get().getRepositorySession(), request);
                if (result.getHighestVersion() == null) {
                    throw new UnresolvableModelException(
                            "No versions matched the requested range '" + version + "'", groupId, artifactId, version);
                }
                return result.getHighestVersion().toString();
            } catch (VersionRangeResolutionException e) {
                throw new UnresolvableModelException(e.getMessage(), groupId, artifactId, version, e);
            }
        }
    }
}
