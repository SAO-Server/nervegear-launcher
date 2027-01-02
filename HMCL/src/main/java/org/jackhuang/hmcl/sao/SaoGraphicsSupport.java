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

import org.jackhuang.hmcl.java.JavaRuntime;
import org.jackhuang.hmcl.util.logging.Logger;
import org.jackhuang.hmcl.util.platform.OperatingSystem;
import org.jackhuang.hmcl.util.platform.SystemInfo;
import org.jackhuang.hmcl.util.platform.hardware.GraphicsCard;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/// GPU vendor detection and Windows discrete-GPU preference registration for Minecraft Java runtimes.
@NotNullByDefault
final class SaoGraphicsSupport {
    /// Utility class.
    private SaoGraphicsSupport() {
    }

    /// Returns the game's graphics card, preferring discrete GPUs; null when HMCL's hardware probe finds none.
    private static @Nullable GraphicsCard gameCard() {
        @Nullable List<GraphicsCard> cards = SystemInfo.getGraphicsCards();
        if (cards == null || cards.isEmpty()) return null;
        for (GraphicsCard card : cards) {
            if (card.getType() == GraphicsCard.Type.Discrete) return card;
        }
        return cards.get(0);
    }

    /// Detects the primary graphics card vendor name ("NVIDIA", "AMD", "Intel", or null) off the UI thread.
    static CompletableFuture<@Nullable String> graphicsVendor() {
        return CompletableFuture.supplyAsync(() -> {
            @Nullable GraphicsCard card = gameCard();
            if (card == null) return null;
            String name = (card.getVendor() == null ? "" : card.getVendor().toString()) + " " + card.getName();
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.contains("nvidia") || lower.contains("geforce") || lower.contains("quadro")) return "NVIDIA";
            if (lower.contains("amd") || lower.contains("radeon") || lower.contains("ati ")) return "AMD";
            if (lower.contains("intel")) return "Intel";
            return null;
        });
    }

    /// Returns whether Windows high-performance GPU preference registration is applicable on this host.
    static boolean canPreferDiscreteGpu() {
        if (OperatingSystem.CURRENT_OS != OperatingSystem.WINDOWS) return false;
        @Nullable List<GraphicsCard> cards = SystemInfo.getGraphicsCards();
        return cards != null && cards.stream().anyMatch(c -> c.getType() == GraphicsCard.Type.Discrete);
    }

    /// Registers Windows DirectX high-performance GPU preference for the configured and discovered Java executables.
    static CompletableFuture<Void> preferDiscreteGpu(Supplier<@Nullable Path> selectedJava, SaoGameBridge game) {
        if (OperatingSystem.CURRENT_OS != OperatingSystem.WINDOWS) {
            return CompletableFuture.failedFuture(new IOException("只在 Windows 上可用"));
        }
        return CompletableFuture.runAsync(() -> {
            Set<Path> binaries = new LinkedHashSet<>();
            @Nullable Path picked = selectedJava.get();
            if (picked != null) binaries.add(picked);
            try {
                for (JavaRuntime runtime : game.availableJava()) {
                    binaries.add(runtime.getBinary());
                }
            } catch (Exception unavailable) {
                Logger.LOG.warning("Discrete GPU preference: Java list unavailable", unavailable);
            }
            Set<Path> targets = new LinkedHashSet<>();
            for (Path binary : binaries) {
                Path bin = binary.toAbsolutePath().getParent();
                if (bin == null) continue;
                for (String exe : new String[]{"java.exe", "javaw.exe"}) {
                    if (Files.isRegularFile(bin.resolve(exe))) targets.add(bin.resolve(exe));
                }
            }
            if (targets.isEmpty()) throw new CompletionException(new IOException("没找到游戏用的 Java"));
            for (Path exe : targets) {
                try {
                    // GpuPreference=2 is "high performance", the value Windows' own Graphics settings page writes.
                    Process p = new ProcessBuilder("reg", "add",
                            "HKCU\\Software\\Microsoft\\DirectX\\UserGpuPreferences",
                            "/v", exe.toString(), "/t", "REG_SZ", "/d", "GpuPreference=2;", "/f")
                            .redirectErrorStream(true)
                            .start();
                    p.getInputStream().readAllBytes();
                    if (!p.waitFor(20, TimeUnit.SECONDS) || p.exitValue() != 0) {
                        throw new IOException("reg add exit " + (p.isAlive() ? "timeout" : p.exitValue()));
                    }
                } catch (IOException | InterruptedException failed) {
                    if (failed instanceof InterruptedException) Thread.currentThread().interrupt();
                    Logger.LOG.warning("Discrete GPU preference failed for " + exe, failed);
                    throw new CompletionException(new IOException("设置独显失败"));
                }
            }
            Logger.LOG.info("Discrete GPU preference set for " + targets.size() + " Java executables");
        });
    }
}
