package org.codehaus.mojo.license;

/*
 * #%L
 * License Maven Plugin
 * %%
 * Copyright (C) 2026 Codehaus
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
 * You should have received a copy of the GNU Lesser General Public
 * License along with this program.  If not, see
 * <http://www.gnu.org/licenses/lgpl-3.0.html>.
 * #L%
 */

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.maven.project.MavenProject;
import org.apache.maven.project.MavenProjectHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class AbstractLicenseNameMojoTest {

    @TempDir
    Path projectDir;

    @Test
    void excludesDeclaredModulesWhenScanningProjectRoot() throws IOException {
        Files.createDirectories(projectDir.resolve("child"));
        Files.createDirectories(projectDir.resolve("src"));
        Files.createDirectories(projectDir.resolve("target"));
        Files.write(projectDir.resolve("pom.xml"), new byte[0]);
        Files.write(projectDir.resolve("child/pom.xml"), new byte[0]);
        Files.write(projectDir.resolve("src/Example.java"), new byte[0]);
        Files.write(projectDir.resolve("target/generated.java"), new byte[0]);

        MavenProject project = new MavenProject();
        project.setFile(projectDir.resolve("pom.xml").toFile());
        project.getModel().setModules(Arrays.asList("child"));

        TestMojo mojo = new TestMojo();
        mojo.project = project;

        Map<File, String[]> files = new HashMap<>();
        mojo.getFilesToTreatForRoots(
                new String[] {"**/*"}, new String[] {"target/**"}, Arrays.asList(projectDir.toString()), files);

        List<String> included = Arrays.asList(files.get(projectDir.toFile()));
        assertTrue(included.contains("pom.xml"));
        assertTrue(included.contains("src" + File.separator + "Example.java"));
        assertFalse(included.contains("child" + File.separator + "pom.xml"));
        assertFalse(included.contains("target" + File.separator + "generated.java"));
    }

    @Test
    void excludesBuildDirectoryWhenScanningProjectRoot() throws IOException {
        Files.createDirectories(projectDir.resolve("src"));
        Files.createDirectories(projectDir.resolve("build-output"));
        Files.write(projectDir.resolve("src/Example.java"), new byte[0]);
        Files.write(projectDir.resolve("build-output/generated.java"), new byte[0]);

        MavenProject project = new MavenProject();
        project.setFile(projectDir.resolve("pom.xml").toFile());
        project.getBuild().setDirectory(projectDir.resolve("build-output").toString());

        TestMojo mojo = new TestMojo();
        mojo.project = project;

        Map<File, String[]> files = new HashMap<>();
        mojo.getFilesToTreatForRoots(new String[] {"**/*"}, null, Arrays.asList(projectDir.toString()), files);

        List<String> included = Arrays.asList(files.get(projectDir.toFile()));
        assertTrue(included.contains("src" + File.separator + "Example.java"));
        assertFalse(included.contains("build-output" + File.separator + "generated.java"));
    }

    @Test
    void doesNotExcludeAnythingWhenNoModulesAreDeclared() throws IOException {
        Files.createDirectories(projectDir.resolve("child"));
        Files.write(projectDir.resolve("pom.xml"), new byte[0]);
        Files.write(projectDir.resolve("child/pom.xml"), new byte[0]);

        MavenProject project = new MavenProject();
        project.setFile(projectDir.resolve("pom.xml").toFile());
        TestMojo mojo = new TestMojo();
        mojo.project = project;

        Map<File, String[]> files = new HashMap<>();
        mojo.getFilesToTreatForRoots(new String[] {"**/*"}, null, Arrays.asList(projectDir.toString()), files);

        List<String> included = Arrays.asList(files.get(projectDir.toFile()));
        assertTrue(included.contains("pom.xml"));
        assertTrue(included.contains("child" + File.separator + "pom.xml"));
    }

    @Test
    void moduleEqualToRootDoesNotExcludeTheRootItself() throws IOException {
        Files.write(projectDir.resolve("pom.xml"), new byte[0]);

        MavenProject project = new MavenProject();
        project.setFile(projectDir.resolve("pom.xml").toFile());
        project.getModel().setModules(Arrays.asList("."));
        TestMojo mojo = new TestMojo();
        mojo.project = project;

        Map<File, String[]> files = new HashMap<>();
        mojo.getFilesToTreatForRoots(new String[] {"**/*"}, null, Arrays.asList(projectDir.toString()), files);

        assertTrue(Arrays.asList(files.get(projectDir.toFile())).contains("pom.xml"));
    }

    @Test
    void moduleOutsideARootDoesNotAffectTheOtherRoot() throws IOException {
        Path other = projectDir.resolve("other");
        Files.createDirectories(other);
        Files.write(projectDir.resolve("pom.xml"), new byte[0]);
        Files.write(other.resolve("pom.xml"), new byte[0]);

        MavenProject project = new MavenProject();
        project.setFile(projectDir.resolve("pom.xml").toFile());
        project.getModel().setModules(Arrays.asList("other"));
        TestMojo mojo = new TestMojo();
        mojo.project = project;

        Map<File, String[]> files = new HashMap<>();
        mojo.getFilesToTreatForRoots(
                new String[] {"**/*"}, null, Arrays.asList(projectDir.toString(), other.toString()), files);

        assertTrue(Arrays.asList(files.get(projectDir.toFile())).contains("pom.xml"));
        assertTrue(Arrays.asList(files.get(other.toFile())).contains("pom.xml"));
    }

    @Test
    void supportsAbsoluteIncludesAndExcludes() throws IOException {
        Files.createDirectories(projectDir.resolve("src/generated"));
        Files.write(projectDir.resolve("pom.xml"), new byte[0]);
        Files.write(projectDir.resolve("src/Example.java"), new byte[0]);
        Files.write(projectDir.resolve("src/Excluded.java"), new byte[0]);
        Files.write(projectDir.resolve("src/generated/Gen.java"), new byte[0]);

        MavenProject project = new MavenProject();
        project.setFile(projectDir.resolve("pom.xml").toFile());
        TestMojo mojo = new TestMojo();
        mojo.project = project;

        Map<File, String[]> files = new HashMap<>();
        mojo.getFilesToTreatForRoots(
                new String[] {projectDir.resolve("src").toAbsolutePath() + "/**"},
                new String[] {
                    projectDir.resolve("src/Excluded.java").toAbsolutePath().toString(),
                    projectDir.resolve("src/generated").toAbsolutePath() + "/"
                },
                Arrays.asList(projectDir.toString()),
                files);

        List<String> included = Arrays.asList(files.get(projectDir.toFile()));
        assertTrue(included.contains("src" + File.separator + "Example.java"));
        assertFalse(included.contains("pom.xml"));
        assertFalse(included.contains("src" + File.separator + "Excluded.java"));
        assertFalse(included.contains("src" + File.separator + "generated" + File.separator + "Gen.java"));
    }

    @Test
    void absoluteIncludesOnlyApplyToMatchingRoots() throws IOException {
        Path src = projectDir.resolve("src");
        Path other = projectDir.resolve("other");
        Files.createDirectories(src);
        Files.createDirectories(other);
        Files.write(src.resolve("Example.java"), new byte[0]);
        Files.write(other.resolve("Other.java"), new byte[0]);

        MavenProject project = new MavenProject();
        project.setFile(projectDir.resolve("pom.xml").toFile());
        TestMojo mojo = new TestMojo();
        mojo.project = project;

        Map<File, String[]> files = new HashMap<>();
        mojo.getFilesToTreatForRoots(
                new String[] {src.toAbsolutePath() + "/**"},
                null,
                Arrays.asList(src.toString(), other.toString()),
                files);

        assertTrue(Arrays.asList(files.get(src.toFile())).contains("Example.java"));
        assertFalse(files.containsKey(other.toFile()));
    }

    @Test
    void leadingSeparatorStaysRelativeToTheRoot() throws IOException {
        Files.createDirectories(projectDir.resolve("foo"));
        Files.write(projectDir.resolve("foo/A.java"), new byte[0]);
        Files.write(projectDir.resolve("B.java"), new byte[0]);
        String nested = "foo" + File.separator + "A.java";

        assertArrayEquals(new String[] {nested}, scanProjectDir("/foo/**", null));
        assertArrayEquals(new String[] {"B.java"}, scanProjectDir("**", "/foo/**"));
        assertArrayEquals(new String[] {nested}, scanProjectDir("**", "/B.java"));
    }

    private String[] scanProjectDir(String include, String exclude) {
        MavenProject project = new MavenProject();
        project.setFile(projectDir.resolve("pom.xml").toFile());
        TestMojo mojo = new TestMojo();
        mojo.project = project;

        Map<File, String[]> files = new HashMap<>();
        mojo.getFilesToTreatForRoots(
                new String[] {include},
                exclude == null ? null : new String[] {exclude},
                Arrays.asList(projectDir.toString()),
                files);
        return files.get(projectDir.toFile());
    }

    @Test
    void absolutePatternAboveRootAppliesWhenRecursive() throws IOException {
        Path src = projectDir.resolve("src");
        Files.createDirectories(src);
        Files.write(src.resolve("Example.java"), new byte[0]);
        Files.write(src.resolve("Skip.java"), new byte[0]);
        Files.write(src.resolve("readme.txt"), new byte[0]);

        MavenProject project = new MavenProject();
        project.setFile(projectDir.resolve("pom.xml").toFile());
        TestMojo mojo = new TestMojo();
        mojo.project = project;

        Map<File, String[]> files = new HashMap<>();
        mojo.getFilesToTreatForRoots(
                new String[] {projectDir.toAbsolutePath() + "/**/*.java"},
                new String[] {src.resolve("Skip.java").toAbsolutePath().toString()},
                Arrays.asList(src.toString()),
                files);

        List<String> included = Arrays.asList(files.get(src.toFile()));
        assertTrue(included.contains("Example.java"));
        assertFalse(included.contains("Skip.java"));
        assertFalse(included.contains("readme.txt"));
    }

    private static class TestMojo extends AbstractLicenseNameMojo {

        TestMojo() {
            super(mock(MavenProjectHelper.class));
        }

        @Override
        public boolean isSkip() {
            return false;
        }

        @Override
        protected void init() {}

        @Override
        protected void doAction() {}
    }
}
