/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2026 huangyuhui <huanghongxun2008@126.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.jackhuang.hmcl.util.io;

import kala.compress.archivers.tar.TarArchiveEntry;
import kala.compress.archivers.tar.TarArchiveOutputStream;
import org.jackhuang.hmcl.util.tree.TarFileTree;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/// Checks in-memory response and archive resource limits with local, bounded fixtures.
@NotNullByDefault
class InputBudgetTest {
    /// Contains only disposable archive fixtures.
    @TempDir Path directory;

    /// Decoding is bounded in decoded bytes while normal compressed text remains readable.
    @Test void readsAndBoundsGzipTextAfterDecoding() throws Exception {
        assertEquals("fixture", NetworkUtils.readFullyAsString(gzipResponse("fixture".getBytes(UTF_8), 1)));
        assertThrows(IOException.class, () -> NetworkUtils.readFullyAsString(gzipResponse(new byte[8192], 2049)));
    }

    /// Represents a URL connection whose entire response is provided by an in-memory compressed stream.
    private static URLConnection gzipResponse(byte[] data, int copies) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(bytes)) {
            for (int i = 0; i < copies; i++) gzip.write(data);
        }
        return new URLConnection(URI.create("https://fixture.invalid").toURL()) {
            /// The fixture already has a body and never opens a socket.
            @Override public void connect() { }

            /// Supplies the compressed response bytes.
            @Override public InputStream getInputStream() {
                return new ByteArrayInputStream(bytes.toByteArray());
            }

            /// Reports the encoding used by the fixture.
            @Override public String getContentEncoding() { return "gzip"; }
        };
    }

    /// Ordinary ZIP and ZIP64 central directories and extraction remain available.
    @Test void opensRegularAndZip64Directories() throws Exception {
        Path regular = directory.resolve("regular.zip"), zip64 = directory.resolve("zip64.zip");
        try (var output = new ZipOutputStream(Files.newOutputStream(regular))) {
            output.putNextEntry(new ZipEntry("maps/fixture.txt"));
            output.write("fixture".getBytes(UTF_8));
        }
        Path extracted = directory.resolve("extracted");
        new Unzipper(regular, extracted).unzip();
        assertEquals("fixture", Files.readString(extracted.resolve("maps/fixture.txt")));
        try (var output = new ZipOutputStream(Files.newOutputStream(zip64))) {
            for (int i = 0; i < 65536; i++) output.putNextEntry(new ZipEntry("entries/" + i));
        }
        ArchiveLimits.checkZip(zip64);
    }

    /// Opens a small TAR.GZ produced by the regular TAR writer.
    @Test void opensBoundedCompressedTar() throws Exception {
        Path archive = directory.resolve("fixture.tar.gz");
        byte[] value = "test".getBytes(UTF_8);
        try (GZIPOutputStream gzip = new GZIPOutputStream(Files.newOutputStream(archive));
             TarArchiveOutputStream output = new TarArchiveOutputStream(gzip)) {
            var member = new TarArchiveEntry("runtime/fixture");
            member.setSize(value.length);
            output.putArchiveEntry(member);
            output.write(value);
            output.closeArchiveEntry();
        }
        try (TarFileTree tree = TarFileTree.open(archive)) {
            assertEquals("test", tree.readTextEntry("runtime/fixture"));
        }
    }

    /// Multiple accepted paths collectively consume the remaining tree budget.
    @Test void accountsForPathComponentsAcrossEntries() throws Exception {
        int remaining = ArchiveLimits.remainingPathComponents("maps/a/region.dat", 5);
        assertEquals(2, remaining);
        assertThrows(IOException.class, () -> ArchiveLimits.remainingPathComponents("maps/b/region.dat", remaining));
        assertEquals(0, ArchiveLimits.remainingPathComponents("maps/icon.png", remaining));
    }

    /// Expanded bytes beyond the checked size cannot be streamed to the destination.
    @Test void enforcesCheckedEntryBoundary() throws Exception {
        var output = new ByteArrayOutputStream();
        assertThrows(IOException.class, () -> ArchiveLimits.copyEntry(new ByteArrayInputStream(new byte[5]), output, 4));
        assertTrue(output.size() <= 4);
        assertThrows(IOException.class, () -> ArchiveLimits.entrySize(ArchiveLimits.EXPANDED_BYTES, 100, ArchiveLimits.EXPANDED_BYTES));
    }
}
