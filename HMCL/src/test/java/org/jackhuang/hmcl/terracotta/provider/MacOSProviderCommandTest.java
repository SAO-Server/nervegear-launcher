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
package org.jackhuang.hmcl.terracotta.provider;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/// Tests the macOS command arguments without running an installer or requesting elevation.
@NotNullByDefault
class MacOSProviderCommandTest {
    /// Package paths and translated prompt strings remain separate from the compiled script.
    @Test void sendsPackageAndPromptAsArguments() {
        Path packagePath = Path.of("Fixture's folder", "Package.pkg");
        String prompt = "Install \"Terracotta\"";
        var command = MacOSProvider.installCommand(packagePath, prompt);
        assertEquals("/usr/bin/osascript", command.get(0));
        assertEquals(packagePath.toString(), command.get(3));
        assertEquals(prompt, command.get(4));
        assertTrue(command.get(2).contains("quoted form of packagePath"));
        assertFalse(command.get(2).contains(packagePath.toString()));
        assertFalse(command.get(2).contains(prompt));
    }
}
