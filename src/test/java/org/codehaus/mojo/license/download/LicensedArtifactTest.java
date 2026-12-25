package org.codehaus.mojo.license.download;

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
 * You should have received a copy of the GNU General Lesser Public
 * License along with this program.  If not, see
 * <http://www.gnu.org/licenses/lgpl-3.0.html>.
 * #L%
 */

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.codehaus.mojo.license.extended.ExtendedInfo;
import org.codehaus.mojo.license.extended.InfoFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LicensedArtifactTest {

    @TempDir
    File tempDir;

    /** Dependencies are not always archives; a {@code pom} or native dependency must not lose its extended info. */
    @Test
    void extendedInfoOfNonArchiveArtifact() throws IOException {
        final File file = new File(tempDir, "test-1.0.pom");
        Files.write(file.toPath(), "<project/>".getBytes(StandardCharsets.UTF_8));

        final ExtendedInfo extendedInfo = quietExtendedInfoOf(file, "pom");

        assertNotNull(extendedInfo);
        assertTrue(extendedInfo.getInfoFiles().isEmpty());
    }

    /** A reactor dependency that is not packaged yet resolves to its {@code target/classes} directory. */
    @Test
    void extendedInfoOfDirectoryArtifact() throws IOException {
        final File directory = new File(tempDir, "classes");
        Files.createDirectory(directory.toPath());

        final ExtendedInfo extendedInfo = quietExtendedInfoOf(directory, "jar");

        assertNotNull(extendedInfo);
        assertTrue(extendedInfo.getInfoFiles().isEmpty());
    }

    /** A broken archive is not the same as a dependency that is no archive: its license information is missing. */
    @Test
    void extendedInfoOfBrokenJarArtifactWarns() throws IOException {
        final File file = new File(tempDir, "test-1.0.jar");
        Files.write(file.toPath(), "PK".getBytes(StandardCharsets.UTF_8));

        assertWarnsAbout(file);
    }

    @Test
    void extendedInfoOfMissingJarArtifactWarns() {
        assertWarnsAbout(new File(tempDir, "test-1.0.jar"));
    }

    @Test
    void extendedInfoOfJarArtifact() throws IOException {
        final File file = new File(tempDir, "test-1.0.jar");
        try (OutputStream out = Files.newOutputStream(file.toPath())) {
            writeJar(out);
        }

        assertExtendedInfoOfJar(extendedInfoOf(file, "jar"));
    }

    /** A self-executing jar starts with a shell script instead of the ZIP signature. */
    @Test
    void extendedInfoOfJarArtifactWithShellPrefix() throws IOException {
        final File file = new File(tempDir, "test-1.0.jar");
        try (OutputStream out = Files.newOutputStream(file.toPath())) {
            out.write("#!/bin/sh\nexec java -jar \"$0\" \"$@\"\n".getBytes(StandardCharsets.UTF_8));
            writeJar(out);
        }

        assertExtendedInfoOfJar(extendedInfoOf(file, "jar"));
    }

    private static void writeJar(OutputStream out) throws IOException {
        final Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.IMPLEMENTATION_VENDOR, "The Test Project");
        try (JarOutputStream jar = new JarOutputStream(out, manifest)) {
            jar.putNextEntry(new JarEntry("META-INF/LICENSE.txt"));
            jar.write("Apache License, Version 2.0".getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
    }

    private static void assertExtendedInfoOfJar(ExtendedInfo extendedInfo) {
        assertNotNull(extendedInfo);
        assertEquals("The Test Project", extendedInfo.getImplementationVendor());
        assertEquals(1, extendedInfo.getInfoFiles().size());
        final InfoFile infoFile = extendedInfo.getInfoFiles().get(0);
        assertEquals("META-INF/LICENSE.txt", infoFile.getFileName());
        assertEquals(InfoFile.Type.LICENSE, infoFile.getType());
    }

    private static void assertWarnsAbout(File file) {
        final ByteArrayOutputStream err = new ByteArrayOutputStream();
        final ExtendedInfo extendedInfo = extendedInfoOf(file, "jar", err);
        assertTrue(extendedInfo.getInfoFiles().isEmpty());
        assertTrue(err.toString().contains("Can't open zip file"), err.toString());
    }

    /** Like {@link #extendedInfoOf(File, String)}, and fails if anything is logged at the default level. */
    private static ExtendedInfo quietExtendedInfoOf(File file, String type) {
        final ByteArrayOutputStream err = new ByteArrayOutputStream();
        final ExtendedInfo extendedInfo = extendedInfoOf(file, type, err);
        assertEquals("", err.toString());
        return extendedInfo;
    }

    private static ExtendedInfo extendedInfoOf(File file, String type, ByteArrayOutputStream err) {
        final PrintStream originalErr = System.err;
        try {
            System.setErr(new PrintStream(err, true));
            return extendedInfoOf(file, type);
        } finally {
            System.setErr(originalErr);
        }
    }

    private static ExtendedInfo extendedInfoOf(File file, String type) {
        final Artifact artifact =
                new DefaultArtifact("org.test", "test", "1.0", "compile", type, null, new DefaultArtifactHandler(type));
        artifact.setFile(file);
        final ExtendedInfo extendedInfo =
                new LicensedArtifact.Builder(artifact, true).build().getExtendedInfos();
        assertSame(artifact, extendedInfo.getArtifact());
        return extendedInfo;
    }
}
