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
import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import org.jackhuang.hmcl.sao.SaoLauncherService;
import org.jackhuang.hmcl.sao.SaoMicrosoftFlow;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies that every floating app window built by SaoApps detaches all service listeners on close.
@NotNullByDefault
class SaoAppsDisposeTest {
    /// Opens and closes every SaoApps window and asserts zero leaked service list/property listeners.
    @Test void closingAppWindowsDetachesAllServiceListeners() throws Exception {
        System.setProperty("glass.taskbarApplication", "false");
        Platform.startup(() -> { });
        try {
            AtomicInteger activeListeners = new AtomicInteger();
            SaoFakeService delegate = new SaoFakeService();
            SaoLauncherService tracked = wrapService(delegate, activeListeners);

            List<SaoApps.Maker> makers = List.of(
                    SaoApps::settings,
                    SaoFriendsApp::make,
                    SaoSkinApp::make,
                    SaoApps::worlds,
                    SaoApps::multiplayer,
                    SaoApps::packs,
                    SaoApps::screenshots,
                    SaoApps::logs,
                    SaoApps::java,
                    SaoApps::downloads,
                    SaoApps::about,
                    (service, close) -> SaoPackApp.make(service, close, SaoPackApp.Mode.PACK),
                    (service, close) -> SaoPackApp.make(service, close, SaoPackApp.Mode.LAUNCHER)
            );

            for (SaoApps.Maker maker : makers) {
                int before = activeListeners.get();
                SaoFloatWindow window = fx(() -> maker.make(tracked, () -> { }));
                assertTrue(activeListeners.get() > before, "Expected window to attach at least one service listener");
                fx(() -> {
                    window.close(() -> { });
                    // Second dispose must be idempotent.
                    window.dispose();
                    return null;
                });
                assertEquals(before, activeListeners.get(), "Window leaked service listeners after close");
            }

            // Verify SaoMicrosoftApp detaches its SaoMicrosoftFlow state listener on close without closeByUser().
            AtomicInteger flowListeners = new AtomicInteger();
            CountingObjectProperty<SaoMicrosoftFlow.State> flowState = new CountingObjectProperty<>(
                    new SimpleObjectProperty<>(new SaoMicrosoftFlow.State(
                            SaoMicrosoftFlow.Kind.STARTING, "", "", "", "", "", "")),
                    flowListeners);
            SaoMicrosoftFlow fakeFlow = new SaoMicrosoftFlow() {
                @Override public ReadOnlyObjectProperty<State> state() {
                    return flowState;
                }

                @Override public void openBrowser() { }

                @Override public void useDeviceCode() { }

                @Override public void cancel() { }
            };
            SaoFloatWindow msWindow = fx(() -> SaoMicrosoftApp.make(() -> fakeFlow, () -> { }));
            assertEquals(1, flowListeners.get(), "Expected Microsoft app to listen to flow state");
            fx(() -> {
                msWindow.close(() -> { });
                msWindow.dispose();
                return null;
            });
            assertEquals(0, flowListeners.get(), "Microsoft app leaked flow state listener after close");
        } finally {
            Platform.exit();
        }
    }

    /// Runs a callable on the JavaFX Application Thread and waits for completion.
    private static <T> T fx(Callable<T> call) throws Exception {
        FutureTask<T> task = new FutureTask<>(call);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }

    /// Proxies a SaoLauncherService so returned ObservableList and ReadOnly*Property views count active listeners.
    private static SaoLauncherService wrapService(SaoLauncherService delegate, AtomicInteger activeListeners) {
        Map<Object, Object> cache = new IdentityHashMap<>();
        return (SaoLauncherService) Proxy.newProxyInstance(
                SaoLauncherService.class.getClassLoader(),
                new Class<?>[]{SaoLauncherService.class},
                (proxy, method, args) -> {
                    @Nullable Object result = method.invoke(delegate, args);
                    if (result == null) return null;
                    if (result instanceof ObservableList<?> list) {
                        return cache.computeIfAbsent(list, ignored -> wrapList(list, activeListeners));
                    }
                    if (result instanceof ReadOnlyStringProperty prop) {
                        return cache.computeIfAbsent(prop, ignored -> new CountingStringProperty(prop, activeListeners));
                    }
                    if (result instanceof ReadOnlyDoubleProperty prop) {
                        return cache.computeIfAbsent(prop, ignored -> new CountingDoubleProperty(prop, activeListeners));
                    }
                    if (result instanceof ReadOnlyBooleanProperty prop) {
                        return cache.computeIfAbsent(prop, ignored -> new CountingBooleanProperty(prop, activeListeners));
                    }
                    if (result instanceof ReadOnlyObjectProperty<?> prop) {
                        return cache.computeIfAbsent(prop, ignored -> new CountingObjectProperty<>(prop, activeListeners));
                    }
                    return result;
                });
    }

    /// Wraps an ObservableList to track addListener/removeListener balance.
    private static Object wrapList(ObservableList<?> target, AtomicInteger activeListeners) {
        return Proxy.newProxyInstance(
                ObservableList.class.getClassLoader(),
                new Class<?>[]{ObservableList.class},
                (proxy, method, args) -> {
                    if ("addListener".equals(method.getName()) && args != null && args.length == 1
                            && (args[0] instanceof ListChangeListener<?> || args[0] instanceof InvalidationListener)) {
                        activeListeners.incrementAndGet();
                    } else if ("removeListener".equals(method.getName()) && args != null && args.length == 1
                            && (args[0] instanceof ListChangeListener<?> || args[0] instanceof InvalidationListener)) {
                        activeListeners.decrementAndGet();
                    }
                    return method.invoke(target, args);
                });
    }

    /// Tracks listener add/remove counts on a String property.
    private static final class CountingStringProperty extends SimpleStringProperty {
        /// Shared listener balance counter.
        private final AtomicInteger counter;

        /// Wraps the initial value of a service string property.
        private CountingStringProperty(ReadOnlyStringProperty delegate, AtomicInteger counter) {
            super(delegate.get());
            this.counter = counter;
        }

        @Override public void addListener(ChangeListener<? super @Nullable String> listener) {
            counter.incrementAndGet();
            super.addListener(listener);
        }

        @Override public void removeListener(ChangeListener<? super @Nullable String> listener) {
            counter.decrementAndGet();
            super.removeListener(listener);
        }

        @Override public void addListener(InvalidationListener listener) {
            counter.incrementAndGet();
            super.addListener(listener);
        }

        @Override public void removeListener(InvalidationListener listener) {
            counter.decrementAndGet();
            super.removeListener(listener);
        }
    }

    /// Tracks listener add/remove counts on an Object property.
    private static final class CountingObjectProperty<T> extends SimpleObjectProperty<T> {
        /// Shared listener balance counter.
        private final AtomicInteger counter;

        /// Wraps the initial value of a service object property.
        private CountingObjectProperty(ReadOnlyObjectProperty<T> delegate, AtomicInteger counter) {
            super(delegate.get());
            this.counter = counter;
        }

        @Override public void addListener(ChangeListener<? super T> listener) {
            counter.incrementAndGet();
            super.addListener(listener);
        }

        @Override public void removeListener(ChangeListener<? super T> listener) {
            counter.decrementAndGet();
            super.removeListener(listener);
        }

        @Override public void addListener(InvalidationListener listener) {
            counter.incrementAndGet();
            super.addListener(listener);
        }

        @Override public void removeListener(InvalidationListener listener) {
            counter.decrementAndGet();
            super.removeListener(listener);
        }
    }

    /// Tracks listener add/remove counts on a Double property.
    private static final class CountingDoubleProperty extends SimpleDoubleProperty {
        /// Shared listener balance counter.
        private final AtomicInteger counter;

        /// Wraps the initial value of a service double property.
        private CountingDoubleProperty(ReadOnlyDoubleProperty delegate, AtomicInteger counter) {
            super(delegate.get());
            this.counter = counter;
        }

        @Override public void addListener(ChangeListener<? super Number> listener) {
            counter.incrementAndGet();
            super.addListener(listener);
        }

        @Override public void removeListener(ChangeListener<? super Number> listener) {
            counter.decrementAndGet();
            super.removeListener(listener);
        }

        @Override public void addListener(InvalidationListener listener) {
            counter.incrementAndGet();
            super.addListener(listener);
        }

        @Override public void removeListener(InvalidationListener listener) {
            counter.decrementAndGet();
            super.removeListener(listener);
        }
    }

    /// Tracks listener add/remove counts on a Boolean property.
    private static final class CountingBooleanProperty extends SimpleBooleanProperty {
        /// Shared listener balance counter.
        private final AtomicInteger counter;

        /// Wraps the initial value of a service boolean property.
        private CountingBooleanProperty(ReadOnlyBooleanProperty delegate, AtomicInteger counter) {
            super(delegate.get());
            this.counter = counter;
        }

        @Override public void addListener(ChangeListener<? super Boolean> listener) {
            counter.incrementAndGet();
            super.addListener(listener);
        }

        @Override public void removeListener(ChangeListener<? super Boolean> listener) {
            counter.decrementAndGet();
            super.removeListener(listener);
        }

        @Override public void addListener(InvalidationListener listener) {
            counter.incrementAndGet();
            super.addListener(listener);
        }

        @Override public void removeListener(InvalidationListener listener) {
            counter.decrementAndGet();
            super.removeListener(listener);
        }
    }
}
