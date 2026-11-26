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
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/// Tunnels TLS bytes unchanged to the ARGUS origin when Java's system DNS answer is unusable.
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
    /// Uses the same fixed-candidate connection deadline as the launcher's account HTTPS transport.
    private static final long CONNECT_NANOS = TimeUnit.SECONDS.toNanos(8);
    /// Writes short, credential-free connection diagnostics.
    private static final System.Logger LOG = System.getLogger("NerveGear ARGUS");

    /// Utility class for the process-lifetime listener.
    private SaoArgusTunnel() {
    }

    /// Opens one IPv4 loopback-only listener for the lifetime of the game JVM.
    static Proxy open(SaoArgusDns dns) throws IOException {
        var loopback = InetAddress.getByName("127.0.0.1");
        var listener = new ServerSocket(0, MAX_CONNECTIONS, loopback);
        startDaemon("ARGUS tunnel listener", () -> accept(listener, dns));
        return new Proxy(Proxy.Type.HTTP, listener.getLocalSocketAddress());
    }

    /// Hands only a bounded number of connections to daemon workers.
    private static void accept(ServerSocket listener, SaoArgusDns dns) {
        var permits = new Semaphore(MAX_CONNECTIONS);
        try (listener) {
            while (true) {
                Socket client = listener.accept();
                if (permits.tryAcquire()) {
                    startDaemon("ARGUS tunnel connection", () -> {
                        try (client) {
                            forward(client, dns);
                        } catch (IOException failure) {
                            LOG.log(System.Logger.Level.DEBUG, "ARGUS game tunnel closed: " + failure.getClass().getSimpleName());
                        } finally {
                            permits.release();
                        }
                    });
                } else {
                    client.close();
                }
            }
        } catch (IOException unavailable) {
            LOG.log(System.Logger.Level.WARNING, "ARGUS game DNS tunnel stopped");
        }
    }

    /// Accepts a CONNECT to the sole public origin and leaves TLS and hostname checking to Java HTTPS.
    private static void forward(Socket client, SaoArgusDns dns) throws IOException {
        client.setSoTimeout(3_000);
        var input = new BufferedInputStream(client.getInputStream());
        String line = requestLine(input);
        if (!line.equals("CONNECT " + TARGET + " HTTP/1.1") && !line.equals("CONNECT " + TARGET + " HTTP/1.0")) {
            respond(client, "403 Forbidden");
            return;
        }

        Socket remote;
        try {
            remote = connect(dns);
        } catch (IOException unavailable) {
            LOG.log(System.Logger.Level.WARNING, "ARGUS game DNS tunnel could not reach the account endpoint: "
                    + unavailable.getClass().getSimpleName());
            respond(client, "502 Bad Gateway");
            return;
        }

        try (remote) {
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

    /// Dials resolved addresses directly within one deadline while the game retains the public hostname.
    private static Socket connect(SaoArgusDns dns) throws IOException {
        var addresses = dns.resolve(SaoArgusDns.HOST);
        long deadline = System.nanoTime() + CONNECT_NANOS;
        IOException last = new SocketTimeoutException("ARGUS game connection deadline");
        for (InetAddress address : addresses) {
            long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (remaining <= 0) break;
            var socket = new Socket(Proxy.NO_PROXY);
            try {
                socket.connect(new InetSocketAddress(address, SaoArgusDns.PORT), (int) Math.min(remaining, 4_000));
                return socket;
            } catch (IOException unavailable) {
                socket.close();
                last = unavailable;
            }
        }
        throw last;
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
