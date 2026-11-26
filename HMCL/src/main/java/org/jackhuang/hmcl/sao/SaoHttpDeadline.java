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

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/// Bounds streaming HTTP response reads in both the launcher and game JVMs.
@NotNullByDefault
final class SaoHttpDeadline {
    /// Removes finished timeouts from the scheduler's queue.
    private static final ScheduledThreadPoolExecutor READ_DEADLINES = new ScheduledThreadPoolExecutor(1, task -> {
        var thread = new Thread(task, "ARGUS HTTP read deadline");
        thread.setDaemon(true);
        return thread;
    });

    static {
        READ_DEADLINES.setRemoveOnCancelPolicy(true);
    }

    /// Static HTTP response utility.
    private SaoHttpDeadline() {
    }

    /// Reads at most limit plus one bytes and covers the streaming body with the remaining total budget.
    static byte[] readBounded(InputStream input, long started, Duration timeout, int limit) throws IOException {
        long remaining = timeout.toNanos() - (System.nanoTime() - started);
        if (remaining <= 0) throw new HttpTimeoutException("ARGUS response deadline");
        var expired = new java.util.concurrent.atomic.AtomicBoolean();
        var deadline = READ_DEADLINES.schedule(() -> {
            expired.set(true);
            try { input.close(); } catch (IOException ignored) { }
        }, remaining, TimeUnit.NANOSECONDS);
        try {
            byte[] bytes = input.readNBytes(limit + 1);
            if (expired.get() || System.nanoTime() - started >= timeout.toNanos()) {
                Arrays.fill(bytes, (byte) 0);
                throw new HttpTimeoutException("ARGUS response deadline");
            }
            return bytes;
        } catch (IOException failure) {
            if (expired.get()) throw new HttpTimeoutException("ARGUS response deadline");
            throw failure;
        } finally {
            deadline.cancel(false);
        }
    }

}
