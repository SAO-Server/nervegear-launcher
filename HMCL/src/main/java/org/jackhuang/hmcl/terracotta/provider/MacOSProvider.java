/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2025  huangyuhui <huanghongxun2008@126.com> and contributors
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
package org.jackhuang.hmcl.terracotta.provider;

import org.jackhuang.hmcl.task.Task;
import org.jackhuang.hmcl.terracotta.TerracottaBundle;
import org.jackhuang.hmcl.util.io.FileUtils;
import org.jackhuang.hmcl.util.platform.ManagedProcess;
import org.jackhuang.hmcl.util.platform.SystemUtils;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.jackhuang.hmcl.util.i18n.I18n.i18n;
import static org.jackhuang.hmcl.util.logging.Logger.LOG;

public final class MacOSProvider extends AbstractTerracottaProvider {
    private final Path executable, installer;

    public MacOSProvider(TerracottaBundle bundle, Path executable, Path installer) {
        super(bundle);
        this.executable = executable;
        this.installer = installer;
    }

    @Override
    public Status status() throws IOException {
        if (!Files.exists(Path.of("/Applications/terracotta.app"))) {
            return Status.NOT_EXIST;
        }

        return bundle.status();
    }

    /// Installs the verified package from a private temporary directory.
    @Override
    public Task<?> install(Path pkg) throws IOException {
        return super.install(pkg).thenComposeAsync(() -> {
            Path temporary = Files.createTempDirectory(Path.of("/private/tmp"), "terracotta-pkg-");
            Path movedInstaller = temporary.resolve(FileUtils.getName(installer));
            ManagedProcess process;
            try {
                Files.copy(installer, movedInstaller);
                process = new ManagedProcess(new ProcessBuilder(installCommand(movedInstaller, i18n("terracotta.sudo_installing"))));
            } catch (IOException | RuntimeException failure) {
                removeTemporaryPackage(temporary, movedInstaller);
                throw failure;
            }
            process.pumpInputStream(SystemUtils::onLogLine);
            process.pumpErrorStream(SystemUtils::onLogLine);

            return Task.fromCompletableFuture(process.getProcess().onExit()).thenRunAsync(() -> {
                removeTemporaryPackage(temporary, movedInstaller);
                if (process.getExitCode() != 0) {
                    throw new IllegalStateException(String.format(
                            "Cannot install Terracotta %s: system installer exited with code %d", movedInstaller, process.getExitCode()
                    ));
                }
            });
        });
    }

    /// Passes the package and prompt as data; AppleScript quotes the path for the administrator shell.
    static @Unmodifiable List<String> installCommand(Path packagePath, String prompt) {
        return List.of("/usr/bin/osascript", "-e", """
                on run argv
                    set packagePath to item 1 of argv
                    set promptText to item 2 of argv
                    do shell script ("/usr/sbin/installer -pkg " & quoted form of packagePath & " -target /") with prompt promptText with administrator privileges
                end run
                """, packagePath.toString(), prompt);
    }

    /// Removes the staged installer and its private directory after launch or completion.
    private static void removeTemporaryPackage(Path temporary, Path installer) {
        try {
            Files.deleteIfExists(installer);
            Files.deleteIfExists(temporary);
        } catch (IOException failure) {
            LOG.warning("Cannot remove temporary Terracotta package file.", failure);
        }
    }

    @Override
    public List<String> ofCommandLine(Path path) {
        return List.of(executable.toString(), "--hmcl", path.toString());
    }
}
