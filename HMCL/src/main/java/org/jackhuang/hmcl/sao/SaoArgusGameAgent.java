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
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/// Enables scoped ARGUS connection recovery before authlib-injector starts in the game JVM.
@NotNullByDefault
public final class SaoArgusGameAgent extends ProxySelector {
    /// Keeps the game's existing proxy settings for all normal routes.
    private final @Nullable ProxySelector original;
    /// Reuses the launcher's DNS policy and positive cache in this process.
    private final SaoArgusDns dns;
    /// Records an explicit proxy selection once, without disclosing its address.
    private final AtomicBoolean proxyReported = new AtomicBoolean();
    /// Starts the listener only for the official authentication origin on the direct route.
    private volatile @Nullable Proxy tunnel;

    /// Constructs the selector without opening a listener or making a network request.
    SaoArgusGameAgent(@Nullable ProxySelector original, SaoArgusDns dns) {
        this.original = original;
        this.dns = dns;
    }

    /// Installs the selector before the bundled authlib-injector can open an ARGUS connection.
    public static void premain(@Nullable String ignored) {
        SaoArgusGameLog.start(Path.of("").toAbsolutePath());
        @Nullable ProxySelector original = ProxySelector.getDefault();
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        var dns = new SaoArgusDns(http,
                () -> SaoArgusGameLog.record(System.Logger.Level.INFO, "ARGUS game secure DNS fallback succeeded"));
        ProxySelector.setDefault(new SaoArgusGameAgent(original, dns));
    }

    /// Routes only direct HTTPS requests for the official authentication origin through the recoverable connector.
    @Override
    public @Unmodifiable List<Proxy> select(URI uri) {
        @Unmodifiable List<Proxy> existing = original == null ? List.of(Proxy.NO_PROXY) : original.select(uri);
        if (!SaoArgusDns.isGameOrigin(uri) || existing.isEmpty()) return existing;
        Proxy.Type type = existing.get(0).type();
        if (type != Proxy.Type.DIRECT) {
            if (proxyReported.compareAndSet(false, true))
                SaoArgusGameLog.record(System.Logger.Level.INFO, "ARGUS game route: configured " + type + " proxy");
            return existing;
        }
        try {
            return List.of(tunnel());
        } catch (IOException unavailable) {
            SaoArgusGameLog.record(System.Logger.Level.WARNING, "ARGUS game connection recovery could not start: "
                    + unavailable.getClass().getSimpleName());
            return existing;
        }
    }

    /// Preserves connection-failure notifications for the original proxy routes.
    @Override
    public void connectFailed(URI uri, SocketAddress target, IOException failure) {
        if (SaoArgusDns.isGameOrigin(uri))
            SaoArgusGameLog.record(System.Logger.Level.WARNING, "ARGUS game proxy connection failed: "
                    + failure.getClass().getSimpleName());
        @Nullable Proxy active = tunnel;
        if (original != null && (active == null || !target.equals(active.address()))) {
            original.connectFailed(uri, target, failure);
        }
    }

    /// Creates the game-owned tunnel once, keeping it available after the launcher exits.
    private synchronized Proxy tunnel() throws IOException {
        if (tunnel == null) {
            tunnel = SaoArgusTunnel.open(dns);
            SaoArgusGameLog.record(System.Logger.Level.INFO, "ARGUS game route: direct with TCP recovery");
        }
        return tunnel;
    }
}
