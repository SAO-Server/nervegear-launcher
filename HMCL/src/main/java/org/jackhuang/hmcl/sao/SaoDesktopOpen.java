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
import org.jetbrains.annotations.Unmodifiable;
import org.jackhuang.hmcl.util.platform.OperatingSystem;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/// Shell-free file-manager command construction, including Windows Unicode paths and file selection.
@NotNullByDefault
final class SaoDesktopOpen {
    /// Utility class.
    private SaoDesktopOpen() { }

    /// Each path is one ProcessBuilder argument; no cmd.exe, manual shell quoting, or PATH lookup is used.
    static @Unmodifiable List<String> command(OperatingSystem os, String path, boolean reveal, String systemRoot) {
        return switch (os) {
            case WINDOWS -> reveal ? List.of(systemRoot + "\\explorer.exe", "/select,", path)
                    : List.of(systemRoot + "\\explorer.exe", path);
            case MACOS -> reveal ? List.of("/usr/bin/open", "-R", path) : List.of("/usr/bin/open", path);
            default -> List.of("xdg-open", path);
        };
    }

    /// Opens the requested local object with an operating-system handler, without shell interpolation.
    static void open(Path file, boolean reveal) throws IOException {
        OperatingSystem os = OperatingSystem.CURRENT_OS;
        @Unmodifiable List<String> cmd = command(os, file.toAbsolutePath().toString(), reveal,
                Objects.requireNonNullElse(System.getenv("SystemRoot"), "C:\\Windows"));
        try {
            Process process = new ProcessBuilder(cmd)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            // Some desktop handlers remain attached to the viewer. Do not block pack work or close that app.
            if (process.waitFor(3, TimeUnit.SECONDS) && process.exitValue() != 0) {
                throw new IOException("无法打开系统文件管理器，请手动前往对应目录。");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("打开文件操作已中断，请重试。", interrupted);
        }
    }
}
