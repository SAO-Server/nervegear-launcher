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
package org.jackhuang.hmcl.sao;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;

/// Stores connection diagnostics in the game process so a reopened launcher can export them.
@NotNullByDefault
final class SaoArgusGameLog {
    /// Current connection history relative to the game directory.
    static final String CURRENT = "logs/argus-game.log";
    /// Last rotated connection history relative to the game directory.
    static final String PREVIOUS = "logs/argus-game.previous.log";
    /// Rolls over only after the current file reaches this size.
    private static final int MAX_BYTES = 64 * 1024;
    /// Also forwards diagnostic messages to the game process console.
    private static final System.Logger LOG = System.getLogger("NerveGear ARGUS");
    /// Set only by game agent startup. Persistence is disabled if the directory cannot be written safely.
    private static @Nullable Path instance;

    /// Utility class for the game process.
    private SaoArgusGameLog() {
    }

    /// Uses the game working directory without reading account files, even if the launcher has exited.
    static synchronized void start(Path gameDirectory) {
        instance = gameDirectory;
        record(System.Logger.Level.INFO, "ARGUS game connection recovery initialized");
    }

    /// Writes fixed diagnostic messages and exception class names, with the game clock and process ID.
    /// Callers must never pass request data, addresses, exception messages or credential values.
    static synchronized void record(System.Logger.Level level, String message) {
        LOG.log(level, message);
        if (instance == null) return;
        Path file = instance.resolve(CURRENT);
        Path previous = instance.resolve(PREVIOUS);
        try {
            if (Files.isSymbolicLink(instance) || Files.isSymbolicLink(file.getParent())
                    || Files.isSymbolicLink(file) || Files.isSymbolicLink(previous))
                throw new IOException("Symbolic link in ARGUS diagnostic path");
            Files.createDirectories(file.getParent());
            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) >= MAX_BYTES)
                Files.move(file, previous, StandardCopyOption.REPLACE_EXISTING);
            String row = "[" + OffsetDateTime.now() + "] [pid=" + ProcessHandle.current().pid() + "] " + message + "\n";
            Files.writeString(file, row, StandardOpenOption.CREATE, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | SecurityException failure) {
            instance = null;
            LOG.log(System.Logger.Level.WARNING, "ARGUS game connection log unavailable: "
                    + failure.getClass().getSimpleName());
        }
    }
}
