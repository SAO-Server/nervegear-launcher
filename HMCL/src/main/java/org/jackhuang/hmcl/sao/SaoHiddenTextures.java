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
package org.jackhuang.hmcl.sao;

import com.sun.javafx.tk.RenderJob;
import com.sun.javafx.tk.Toolkit;
import com.sun.prism.GraphicsPipeline;
import com.sun.prism.ResourceFactory;
import com.sun.prism.impl.ResourcePool;
import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jackhuang.hmcl.util.platform.OperatingSystem;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.jackhuang.hmcl.util.logging.Logger.LOG;

/// Lets JavaFX release unused Direct3D textures during a game session while keeping the launcher's scene alive.
@NotNullByDefault
final class SaoHiddenTextures {
    /// Bytes in one MiB, for the texture budget and log.
    private static final long MIB = 1024 * 1024;
    /// Leave room for shared textures and skip cleanup when there is little memory to recover.
    private static final long IDLE_BUDGET = 48 * MIB;
    /// Delay cleanup past brief hides and avoid competing with the first moments of game startup.
    private static final long DELAY_SECONDS = 8;
    /// Changed on the application thread when another game starts or the launcher returns.
    private volatile long generation;

    /// Schedules one cleanup after the main window is put away.
    void afterHide(Stage stage) {
        if (OperatingSystem.CURRENT_OS != OperatingSystem.WINDOWS) return;
        long session = ++generation;
        CompletableFuture.delayedExecutor(DELAY_SECONDS, TimeUnit.SECONDS, Platform::runLater).execute(() -> {
            if (session != generation || stage.isShowing() || !Window.getWindows().isEmpty()) return;
            try {
                Toolkit.getToolkit().addRenderJob(new RenderJob(() -> release(session)));
            } catch (RuntimeException | LinkageError unavailable) {
                LOG.debug("Hidden texture cleanup unavailable", unavailable);
            }
        });
    }

    /// Cancels work queued for a previous hide.
    void cancel() {
        ++generation;
    }

    /// Asks Prism to evict discardable textures on the render thread. The visible pool budget is restored immediately.
    private void release(long session) {
        if (session != generation) return;
        try {
            @Nullable GraphicsPipeline pipeline = GraphicsPipeline.getPipeline();
            if (pipeline == null || !pipeline.getClass().getName().equals("com.sun.prism.d3d.D3DPipeline")) return;
            @Nullable ResourceFactory factory = GraphicsPipeline.getDefaultResourceFactory();
            if (factory == null) return;
            @Nullable ResourcePool<?> pool = factory.getTextureResourcePool();
            if (pool == null) return;
            long before = pool.used();
            long pressure = pool.max() - IDLE_BUDGET;
            if (before <= IDLE_BUDGET + 32 * MIB || pressure <= 0 || session != generation) return;
            long previousTarget = pool.target();
            try {
                // Use the normal eviction path without allocating a texture or lowering the persistent VRAM limit.
                pool.prepareForAllocation(pressure);
            } finally {
                pool.setTarget(previousTarget);
            }
            long after = pool.used();
            LOG.info("Hidden launcher Direct3D textures: " + before / MIB + " -> " + after / MIB + " MiB");
        } catch (RuntimeException | LinkageError unavailable) {
            LOG.debug("Hidden texture cleanup unavailable", unavailable);
        }
    }
}
