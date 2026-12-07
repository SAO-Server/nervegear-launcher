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
package org.jackhuang.hmcl.setting;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Verifies migration and per-user key isolation with disposable credentials only.
@NotNullByDefault
class PrivateAccountFileTest {
    /// Holds ordinary temporary test files.
    @TempDir Path directory;

    /// The legacy payload and its backup become private; a different key cannot open the encrypted bytes.
    @Test void migratesAndPreservesLegacyCredentials() throws Exception {
        Path account = directory.resolve("account-private-data.json");
        String legacy = "{\"fixture\":\"remembered token\",\"extra\":true}";
        Files.writeString(account, legacy);
        boolean posix = Files.getFileStore(directory).supportsFileAttributeView("posix");
        if (posix) Files.setPosixFilePermissions(account, PosixFilePermissions.fromString("rw-r--r--"));

        Path keys = directory.resolve("owner-keys");
        PrivateAccountFile storage = new PrivateAccountFile(keys);
        assertEquals(legacy, storage.load(account).legacyJson());
        storage.migrate(account, legacy);
        assertNull(storage.load(account).legacyJson());
        assertEquals("remembered token", storage.load(account).document().get("fixture").getAsString());
        assertFalse(Files.readString(account).contains("remembered token"));
        Path backup = directory.resolve("account-private-data.json.1");
        assertEquals(storage.load(account).document(), storage.load(backup).document());
        PrivateAccountFile other = new PrivateAccountFile(directory.resolve("other-owner-keys"));
        other.save(directory.resolve("other-credentials.json"), "{}");
        byte[] before = Files.readAllBytes(account);
        assertThrows(IOException.class, () -> other.load(account));
        assertArrayEquals(before, Files.readAllBytes(account));
        if (posix) {
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(account));
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(backup));
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(keys.resolve("key")));
            assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(keys));
        }
    }

    /// Account files may not be redirected through symlinks.
    @Test void refusesLinksBeforeReadingOrWriting() throws Exception {
        assumeTrue(Files.getFileStore(directory).supportsFileAttributeView("posix"));
        Path original = Files.writeString(directory.resolve("original.json"), "{}");
        Path link = Files.createSymbolicLink(directory.resolve("account-private-data.json"), original);
        PrivateAccountFile storage = new PrivateAccountFile(directory.resolve("owner-keys"));
        assertThrows(IOException.class, () -> storage.load(link));
        assertThrows(IOException.class, () -> storage.save(link, "{\"updated\":true}"));
        assertEquals("{}", Files.readString(original));
    }
}
