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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/// Accumulates small HTTP bodies on the client publisher without blocking a request thread on an input stream.
@NotNullByDefault
final class SaoHttpBody implements HttpResponse.BodySubscriber<byte[]> {
    /// Maximum response bytes accepted from the publisher.
    private final int limit;

    /// Holds only bytes already checked against the limit.
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

    /// Completes with the bounded body or the first failure.
    private final CompletableFuture<byte[]> result = new CompletableFuture<>();

    /// Current publisher subscription, which may arrive after the waiting request has already been cancelled.
    private volatile @Nullable Flow.Subscription subscription;

    /// Sets the resource limit for one response.
    SaoHttpBody(int limit) {
        this.limit = limit;
    }

    /// Signals that the body exceeded its resource limit.
    @NotNullByDefault
    static final class TooLarge extends IOException {
        /// Creates a response size exception with a safe diagnostic.
        TooLarge() {
            super("HTTP response exceeds its size limit");
        }
    }

    /// Returns the completion observed by HttpClient.
    @Override
    public CompletionStage<byte[]> getBody() {
        return result;
    }

    /// Applies deferred cancellation or starts reading one chunk at a time.
    @Override
    public void onSubscribe(Flow.Subscription value) {
        subscription = value;
        if (result.isDone()) value.cancel();
        else value.request(1);
    }

    /// Refuses a chunk that would exceed the body limit before copying it.
    @Override
    public void onNext(List<ByteBuffer> chunks) {
        if (result.isDone()) return;
        @Nullable Flow.Subscription current = subscription;
        for (ByteBuffer chunk : chunks) {
            if (chunk.remaining() > limit - bytes.size()) {
                result.completeExceptionally(new TooLarge());
                if (current != null) current.cancel();
                return;
            }
            byte[] copy = new byte[chunk.remaining()];
            chunk.get(copy);
            bytes.writeBytes(copy);
        }
        if (current != null && !result.isDone()) current.request(1);
    }

    /// Propagates an HTTP publisher failure.
    @Override
    public void onError(Throwable failure) {
        result.completeExceptionally(failure);
    }

    /// Publishes a complete response after the final accepted chunk.
    @Override
    public void onComplete() {
        if (!result.isDone()) result.complete(bytes.toByteArray());
    }

    /// Cancels an active or not-yet-delivered subscription.
    void cancel() {
        result.cancel(false);
        @Nullable Flow.Subscription current = subscription;
        if (current != null) current.cancel();
    }
}
