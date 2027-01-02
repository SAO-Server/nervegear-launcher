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
package org.jackhuang.hmcl.ui.sao;

import org.jackhuang.hmcl.sao.SaoLauncherService;
import org.jackhuang.hmcl.sao.SaoServices;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Ensures SaoFakeService never silently leaks into production when no real service is installed.
@NotNullByDefault
class SaoFakeServiceGuardTest {
    @Test void refusesFakeFallbackWithoutExplicitDevFlag() {
        @Nullable String previous = System.getProperty("sao.allowFakeService");
        SaoServices.close();
        try {
            System.clearProperty("sao.allowFakeService");
            assertThrows(IllegalStateException.class, SaoHelmetPage::serviceOrFake);
            assertThrows(IllegalStateException.class, SaoLauncherService::get);

            System.setProperty("sao.allowFakeService", "false");
            assertThrows(IllegalStateException.class, SaoHelmetPage::serviceOrFake);
            assertThrows(IllegalStateException.class, SaoLauncherService::get);
        } finally {
            SaoServices.close();
            if (previous == null) System.clearProperty("sao.allowFakeService");
            else System.setProperty("sao.allowFakeService", previous);
        }
    }

    @Test void allowsFakeFallbackOnlyWhenDevFlagEnabled() {
        @Nullable String previous = System.getProperty("sao.allowFakeService");
        SaoServices.close();
        try {
            System.setProperty("sao.allowFakeService", "true");
            SaoLauncherService resolved = SaoHelmetPage.serviceOrFake();
            assertInstanceOf(SaoFakeService.class, resolved);
            assertSame(resolved, SaoLauncherService.get());
        } finally {
            SaoServices.close();
            if (previous == null) System.clearProperty("sao.allowFakeService");
            else System.setProperty("sao.allowFakeService", previous);
        }
    }
}
