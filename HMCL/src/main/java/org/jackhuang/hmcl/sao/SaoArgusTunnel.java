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

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/// Establishes a direct ARGUS TCP route and then forwards the game's unmodified TLS stream.
@NotNullByDefault
final class SaoArgusTunnel {
    /// Accepts only the endpoint for which the launcher already performs encrypted DNS.
    private static final String TARGET = SaoArgusDns.HOST + ":" + SaoArgusDns.PORT;
    /// Limits connection and thread use even when the remote service does not respond.
    private static final int MAX_CONNECTIONS = 8;
    /// Allows only small HTTP CONNECT headers from the game JVM.
    private static final int MAX_HEADERS = 8192;
    /// Gives the server time to answer a join request while clearing abandoned tunnels.
    private static final int IDLE_MILLIS = 30_000;
    /// Budgets TCP attempts independently for the system and encrypted DNS answers.
    private static final long ROUTE_NANOS = TimeUnit.SECONDS.toNanos(4);
    /// Leaves time for another address if a TCP attempt stalls.
    private static final int ADDRESS_MILLIS = 2_000;

    /// Opens a socket to an already resolved candidate.
    @FunctionalInterface
    @NotNullByDefault
    interface Dialer {
        /// Connects within the supplied timeout and owns resources until the socket is returned.
        Socket connect(InetAddress address, int timeoutMillis) throws IOException;
    }

    /// Utility class for the process-lifetime listener.
    private SaoArgusTunnel() {
    }

    /// Opens one IPv4 loopback-only listener for the lifetime of the game JVM.
    static Proxy open(SaoArgusDns dns) throws IOException {
        return open(dns, SaoArgusTunnel::dial);
    }

    /// Opens the same listener for a supplied TCP connector, so tests can use local endpoints.
    static Proxy open(SaoArgusDns dns, Dialer dialer) throws IOException {
        var loopback = InetAddress.getByName("127.0.0.1");
        var listener = new ServerSocket(0, MAX_CONNECTIONS, loopback);
        startDaemon("ARGUS tunnel listener", () -> accept(listener, dns, dialer));
        return new Proxy(Proxy.Type.HTTP, listener.getLocalSocketAddress());
    }

    /// Hands only a bounded number of connections to daemon workers.
    private static void accept(ServerSocket listener, SaoArgusDns dns, Dialer dialer) {
        var permits = new Semaphore(MAX_CONNECTIONS);
        try (listener) {
            while (true) {
                Socket client = listener.accept();
                if (permits.tryAcquire()) {
                    startDaemon("ARGUS tunnel connection", () -> {
                        try (client) {
                            forward(client, dns, dialer);
                        } catch (IOException failure) {
                            SaoArgusGameLog.record(System.Logger.Level.DEBUG, "ARGUS game tunnel closed: "
                                    + failure.getClass().getSimpleName());
                        } finally {
                            permits.release();
                        }
                    });
                } else {
                    client.close();
                }
            }
        } catch (IOException unavailable) {
            SaoArgusGameLog.record(System.Logger.Level.WARNING, "ARGUS game DNS tunnel stopped");
        }
    }

    /// Accepts a CONNECT to the sole public origin and leaves TLS and hostname checking to Java HTTPS.
    private static void forward(Socket client, SaoArgusDns dns, Dialer dialer) throws IOException {
        client.setSoTimeout(3_000);
        var input = new BufferedInputStream(client.getInputStream());
        String line = requestLine(input);
        if (!line.equals("CONNECT " + TARGET + " HTTP/1.1") && !line.equals("CONNECT " + TARGET + " HTTP/1.0")) {
            respond(client, "403 Forbidden");
            return;
        }

        Socket remote;
        try {
            remote = connect(dns, dialer);
        } catch (IOException unavailable) {
            SaoArgusGameLog.record(System.Logger.Level.WARNING, "ARGUS game TCP connection failed: "
                    + unavailable.getClass().getSimpleName());
            respond(client, "502 Bad Gateway");
            return;
        }

        try (remote) {
            SaoArgusGameLog.record(System.Logger.Level.DEBUG, "ARGUS game TCP connection established");
            client.setSoTimeout(IDLE_MILLIS);
            remote.setSoTimeout(IDLE_MILLIS);
            respond(client, "200 Connection Established");
            startDaemon("ARGUS tunnel upload", () -> upload(input, remote));
            remote.getInputStream().transferTo(client.getOutputStream());
        }
    }

    /// Reads through the CONNECT header terminator without consuming subsequent TLS data.
    private static String requestLine(InputStream input) throws IOException {
        var line = new ByteArrayOutputStream();
        String first = "";
        boolean firstLine = true;
        long started = System.nanoTime();
        for (int index = 0; index < MAX_HEADERS; index++) {
            if (System.nanoTime() - started >= TimeUnit.SECONDS.toNanos(3)) throw new SocketTimeoutException();
            int value = input.read();
            if (value == '\n') {
                if (firstLine) {
                    first = line.toString(StandardCharsets.US_ASCII);
                    firstLine = false;
                } else if (line.size() == 0) {
                    return first;
                }
                line.reset();
            } else if (value == -1) {
                break;
            } else if (value != '\r') {
                line.write(value);
            }
        }
        throw new IOException("Incomplete ARGUS CONNECT headers");
    }

    /// Tries system addresses first, then independently resolves alternatives before forwarding any TLS bytes.
    private static Socket connect(SaoArgusDns dns, Dialer dialer) throws IOException {
        var attempted = new HashSet<InetAddress>();
        try {
            return connectCandidates(dns.systemAddresses(), attempted, dialer);
        } catch (IOException initialFailure) {
            SaoArgusGameLog.record(System.Logger.Level.INFO, "ARGUS game system route failed: "
                    + initialFailure.getClass().getSimpleName() + "; trying encrypted DNS");
            try {
                Socket recovered = connectCandidates(dns.encryptedAddresses(), attempted, dialer);
                SaoArgusGameLog.record(System.Logger.Level.INFO, "ARGUS game TCP connection recovered through encrypted DNS");
                return recovered;
            } catch (IOException recoveryFailure) {
                SaoArgusGameLog.record(System.Logger.Level.INFO, "ARGUS game encrypted DNS route failed: "
                        + recoveryFailure.getClass().getSimpleName());
                initialFailure.addSuppressed(recoveryFailure);
                throw initialFailure;
            }
        }
    }

    /// Dials distinct resolved addresses within one phase deadline without changing the TLS hostname.
    private static Socket connectCandidates(InetAddress @Unmodifiable [] addresses, Set<InetAddress> attempted,
                                            Dialer dialer) throws IOException {
        long deadline = System.nanoTime() + ROUTE_NANOS;
        IOException last = new UnknownHostException("No untried ARGUS address");
        for (InetAddress address : addresses) {
            long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (remaining <= 0) break;
            if (!attempted.add(address)) continue;
            try {
                return dialer.connect(address, (int) Math.min(remaining, ADDRESS_MILLIS));
            } catch (IOException unavailable) {
                last = unavailable;
            }
        }
        throw last;
    }

    /// Binds the socket to the exact resolved address without entering a global proxy selector again.
    private static Socket dial(InetAddress address, int timeoutMillis) throws IOException {
        var socket = new Socket(Proxy.NO_PROXY);
        try {
            socket.connect(new InetSocketAddress(address, SaoArgusDns.PORT), timeoutMillis);
            return socket;
        } catch (IOException failure) {
            try { socket.close(); } catch (IOException closeFailure) { failure.addSuppressed(closeFailure); }
            throw failure;
        }
    }

    /// Relays encrypted game bytes, half-closing the remote write side after the client is done.
    private static void upload(InputStream input, Socket remote) {
        try {
            input.transferTo(remote.getOutputStream());
            remote.shutdownOutput();
        } catch (IOException closed) {
            try { remote.close(); } catch (IOException ignored) { }
        }
    }

    /// Finishes the HTTP CONNECT exchange before TLS starts.
    private static void respond(Socket socket, String status) throws IOException {
        socket.getOutputStream().write(("HTTP/1.1 " + status + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
    }

    /// Makes cleanup automatic when the game exits.
    private static void startDaemon(String name, Runnable task) {
        var thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }
}
