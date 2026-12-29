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

import javafx.application.Platform;
import org.jackhuang.hmcl.ui.FXUtils;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies that system dark-mode probing coalesces off-thread and never blocks the JavaFX Application Thread.
@NotNullByDefault
class SaoThemeTest {
    /// Checks mode decisions and verifies FX-thread calls return immediately while a slow OS probe runs off-thread.
    @Test void systemDarkNeverBlocksFxThreadAndCoalescesAsyncProbes() throws Exception {
        assertTrue(SaoTheme.decide(SaoTheme.Mode.SYSTEM, true, LocalTime.of(10, 0)));
        assertFalse(SaoTheme.decide(SaoTheme.Mode.SYSTEM, false, LocalTime.of(22, 0)));
        assertTrue(SaoTheme.decide(SaoTheme.Mode.SYSTEM, null, LocalTime.of(22, 0)));
        assertFalse(SaoTheme.decide(SaoTheme.Mode.SYSTEM, null, LocalTime.of(10, 0)));

        // When JavaFX 22+ exposes DARK_MODE directly, the OS probe is bypassed.
        if (FXUtils.DARK_MODE != null) return;

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<@Nullable Thread> probeThread = new AtomicReference<>();
        SaoTheme.resetForTest(() -> {
            calls.incrementAndGet();
            probeThread.set(Thread.currentThread());
            entered.countDown();
            try {
                assertTrue(release.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            return Boolean.TRUE;
        });

        System.setProperty("glass.taskbarApplication", "false");
        Platform.startup(() -> { });
        try {
            FutureTask<@Nullable Boolean> fxCall = new FutureTask<>(SaoTheme::systemDark);
            Platform.runLater(fxCall);
            // Must return immediately on the FX thread while the probe is still blocked on release.
            assertNull(fxCall.get(2, TimeUnit.SECONDS));
            assertTrue(entered.await(3, TimeUnit.SECONDS));

            // A concurrent async probe shares the in-flight probe rather than spawning a second subprocess.
            CompletableFuture<@Nullable Boolean> shared = SaoTheme.systemDarkAsync();
            release.countDown();
            assertEquals(Boolean.TRUE, shared.get(3, TimeUnit.SECONDS));
            assertEquals(1, calls.get());
            assertEquals(Boolean.TRUE, SaoTheme.cachedSystemDark());
            Thread worker = probeThread.get();
            assertNotNull(worker);
            assertTrue(worker.isDaemon());
            assertEquals("sao-theme-probe", worker.getName());
        } finally {
            release.countDown();
            SaoTheme.resetForTest();
            Platform.exit();
        }
    }
}
