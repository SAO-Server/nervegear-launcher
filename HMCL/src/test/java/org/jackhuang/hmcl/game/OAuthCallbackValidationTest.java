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
package org.jackhuang.hmcl.game;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises the callback state machine without opening a listener or contacting the provider.
@NotNullByDefault
class OAuthCallbackValidationTest {
    /// A malformed callback leaves the session available for the authentic result.
    @Test void acceptsAnAuthenticCodeAfterInvalidInput() throws Exception {
        try (OAuthServer server = new OAuthServer(0)) {
            assertNull(server.submitCallback(null));
            assertNull(server.submitCallback("code=fixture"));
            assertNull(server.submitCallback("state=" + server.getState()));
            assertNull(server.submitCallback("state=" + server.getState() + "&code=fixture&error=fixture"));
            assertEquals(OAuthServer.CallbackResult.CODE, server.submitCallback("state=" + server.getState() + "&code=fixture&id_token=test"));
            assertEquals("fixture", server.waitFor());
            assertEquals("test", server.getIdToken());
            assertNull(server.submitCallback("state=" + server.getState() + "&code=second"));
            assertEquals("test", server.getIdToken());
        }
    }

    /// A verified redirect configuration error still triggers existing fallback behavior.
    @Test void preservesTheVerifiedRedirectFailureMarker() {
        try (OAuthServer server = new OAuthServer(0)) {
            assertEquals(OAuthServer.CallbackResult.PROVIDER_ERROR,
                    server.submitCallback("state=" + server.getState() + "&error=invalid_request&error_description=redirect_uri"));
            assertEquals("invalid_request redirect_uri", assertThrows(ExecutionException.class, server::waitFor).getCause().getMessage());
        }
    }
}
