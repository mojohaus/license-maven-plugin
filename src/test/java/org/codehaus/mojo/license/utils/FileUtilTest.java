package org.codehaus.mojo.license.utils;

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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.commons.codec.digest.DigestUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FileUtilTest {
    @Test
    void checksumsEmptyFile(@TempDir Path directory) throws IOException {
        Path file = Files.createFile(directory.resolve("empty"));
        assertEquals(DigestUtils.sha1Hex(new byte[0]), FileUtil.sha1(file));
    }

    @Test
    void checksumsBinaryContentAcrossMultipleReads(@TempDir Path directory) throws IOException {
        byte[] content = new byte[8193];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) i;
        }
        Path file = Files.write(directory.resolve("license"), content);
        assertEquals(DigestUtils.sha1Hex(content), FileUtil.sha1(file));
    }
}
