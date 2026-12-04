/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2021  huangyuhui <huanghongxun2008@126.com> and contributors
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
package org.jackhuang.hmcl.game;

import fi.iki.elonen.NanoHTTPD;
import org.jackhuang.hmcl.auth.AuthenticationException;
import org.jackhuang.hmcl.auth.OAuth;
import org.jackhuang.hmcl.event.Event;
import org.jackhuang.hmcl.event.EventManager;
import org.jackhuang.hmcl.theme.Themes;
import org.jackhuang.hmcl.util.StringUtils;
import org.jackhuang.hmcl.util.io.IOUtils;
import org.jackhuang.hmcl.util.io.JarUtils;
import org.jackhuang.hmcl.util.io.NetworkUtils;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import static org.jackhuang.hmcl.util.Lang.thread;
import static org.jackhuang.hmcl.util.i18n.I18n.i18n;
import static org.jackhuang.hmcl.util.logging.Logger.LOG;

/// Local PKCE OAuth callback server used by Microsoft authorization-code login.
public final class OAuthServer extends NanoHTTPD implements OAuth.Session {
    private final int port;
    private final CompletableFuture<String> future = new CompletableFuture<>();
    private final String codeVerifier;
    private final String state;

    public static String lastlyOpenedURL;

    /// An optional token supplied by the accepted provider callback.
    private @Nullable String idToken;

    /// Constructs a listener with a fresh state and PKCE verifier.
    OAuthServer(int port) {
        super("localhost", port);

        this.port = port;

        var encoder = Base64.getUrlEncoder().withoutPadding();
        var random = new SecureRandom();

        {
            // https://datatracker.ietf.org/doc/html/rfc6749#section-4.1.1
            // https://datatracker.ietf.org/doc/html/rfc6749#section-10.12
            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            this.state = encoder.encodeToString(bytes);
        }

        {
            // https://datatracker.ietf.org/doc/html/rfc7636#section-4.1
            byte[] bytes = new byte[64];
            random.nextBytes(bytes);
            this.codeVerifier = encoder.encodeToString(bytes);
        }
    }

    @Override
    public String getCodeVerifier() {
        return codeVerifier;
    }

    @Override
    public String getState() {
        return state;
    }

    @Override
    public String getRedirectURI() {
        return String.format("http://localhost:%d/auth-response", port);
    }

    @Override
    public String waitFor() throws InterruptedException, ExecutionException {
        return future.get();
    }

    @Override
    public @Nullable String getIdToken() {
        return idToken;
    }

    /// Accepts matching OAuth callbacks and preserves only a safe redirect-configuration failure marker.
    @Override
    public Response serve(IHTTPSession session) {
        if (!"/auth-response".equals(session.getUri())) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_HTML, "");
        }

        if (session.getMethod() == Method.POST) {
            try {
                session.parseBody(new HashMap<>());
            } catch (IOException | ResponseException failure) {
                return invalidCallback();
            }
        } else if (session.getMethod() != Method.GET) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_HTML, "");
        }

        @Nullable CallbackResult result = submitCallback(session.getQueryParameterString());
        if (result == null) return invalidCallback();
        if (result == CallbackResult.PROVIDER_ERROR)
            return newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, "Authorization was not completed. You may close this page.");

        String html;
        try {
            html = IOUtils.readFullyAsString(OAuthServer.class.getResourceAsStream("/assets/microsoft_auth.html"))
                    .replace("%style%", Themes.getTheme().toColorScheme().toStyleSheet().replace("-monet", "--monet"))
                    .replace("%lang%", Locale.getDefault().toLanguageTag())
                    .replace("%success%", i18n("message.success"))
                    .replace("%ok%", i18n("button.ok"))
                    .replace("%close_page%", i18n("account.methods.microsoft.close_page"));
        } catch (IOException e) {
            LOG.error("Failed to load html", e);
            return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_HTML, "");
        }
        thread(() -> {
            try {
                Thread.sleep(1000);
                stop();
            } catch (InterruptedException e) {
                LOG.error("Failed to sleep for 1 second");
            }
        });
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=UTF-8", html);
    }

    /// Identifies the authenticated callbacks that can complete the session.
    enum CallbackResult {
        /// A provider code is ready to be redeemed.
        CODE,
        /// The authenticated provider reported a failure or user cancellation.
        PROVIDER_ERROR
    }

    /// Checks a single decoded response and publishes only an authentic, well-formed completion.
    @Nullable CallbackResult submitCallback(@Nullable String parameters) {
        Map<String, @Nullable String> query = new HashMap<>();
        try {
            for (var parameter : NetworkUtils.parseQuery(parameters)) {
                if (query.containsKey(parameter.key())) return null;
                query.put(parameter.key(), parameter.value());
            }
        } catch (IllegalArgumentException failure) {
            return null;
        }
        @Nullable String callbackState = query.get("state");
        if (callbackState == null || !MessageDigest.isEqual(state.getBytes(StandardCharsets.UTF_8),
                callbackState.getBytes(StandardCharsets.UTF_8))) return null;

        @Nullable String code = query.get("code");
        @Nullable String error = query.get("error");
        if (StringUtils.isNotBlank(code) == StringUtils.isNotBlank(error)) return null;

        synchronized (future) {
            if (future.isDone()) return null;
            if (StringUtils.isNotBlank(error)) {
                @Nullable String description = query.get("error_description");
                String marker = "invalid_request".equals(error) && description != null && description.contains("redirect_uri")
                        ? "invalid_request redirect_uri" : "Microsoft authorization was not completed";
                future.completeExceptionally(new AuthenticationException(marker));
                return CallbackResult.PROVIDER_ERROR;
            }
            if (code == null) return null;
            idToken = query.get("id_token");
            future.complete(code);
        }
        return CallbackResult.CODE;
    }

    /// Rejects a malformed or unrelated browser request without completing the login.
    private static Response invalidCallback() {
        return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Invalid authorization response");
    }

    /// Cancels a pending login and releases the loopback listener.
    @Override
    public void close() {
        synchronized (future) {
            if (!future.isDone()) future.completeExceptionally(new AuthenticationException("OAuth server is closing"));
        }
        stop();
    }

    public static class Factory implements OAuth.Callback {
        public final EventManager<GrantDeviceCodeEvent> onGrantDeviceCode = new EventManager<>();
        public final EventManager<LoginCompletedDeviceCodeEvent> onLoginCompletedDeviceCode = new EventManager<>();
        public final EventManager<OpenBrowserEvent> onOpenBrowserAuthorizationCode = new EventManager<>();
        public final EventManager<OpenBrowserEvent> onOpenBrowserDevice = new EventManager<>();

        @Override
        public OAuth.Session startServer() throws IOException, AuthenticationException {
            if (StringUtils.isBlank(getClientId())) {
                throw new MicrosoftAuthenticationNotSupportedException();
            }

            IOException exception = null;
            for (int port : new int[]{29111, 29112, 29113, 29114, 29115}) {
                try {
                    OAuthServer server = new OAuthServer(port);
                    server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true);
                    return server;
                } catch (IOException e) {
                    exception = e;
                }
            }
            throw exception;
        }

        @Override
        public void grantDeviceCode(String userCode, String verificationURI) {
            onGrantDeviceCode.fireEvent(new GrantDeviceCodeEvent(this, userCode, verificationURI));
        }

        @Override
        public void loginCompletedDeviceCode() {
            onLoginCompletedDeviceCode.fireEvent(new LoginCompletedDeviceCodeEvent(this));
        }

        @Override
        public void openBrowser(OAuth.GrantFlow grantFlow, String url) throws IOException {
            lastlyOpenedURL = url;

            switch (grantFlow) {
                case AUTHORIZATION_CODE -> onOpenBrowserAuthorizationCode.fireEvent(new OpenBrowserEvent(this, url));
                case DEVICE -> onOpenBrowserDevice.fireEvent(new OpenBrowserEvent(this, url));
            }
        }

        @Override
        public String getClientId() {
            return System.getProperty("hmcl.microsoft.auth.id",
                    JarUtils.getAttribute("hmcl.microsoft.auth.id", ""));
        }
    }

    public static class GrantDeviceCodeEvent extends Event {
        private final String userCode;
        private final String verificationUri;

        public GrantDeviceCodeEvent(Object source, String userCode, String verificationUri) {
            super(source);
            this.userCode = userCode;
            this.verificationUri = verificationUri;
        }

        public String getUserCode() {
            return userCode;
        }

        public String getVerificationUri() {
            return verificationUri;
        }
    }

    public static class LoginCompletedDeviceCodeEvent extends Event {
        public LoginCompletedDeviceCodeEvent(Object source) {
            super(source);
        }
    }

    public static class OpenBrowserEvent extends Event {
        private final String url;

        public OpenBrowserEvent(Object source, String url) {
            super(source);
            this.url = url;
        }

        public String getUrl() {
            return url;
        }
    }

    public static class MicrosoftAuthenticationNotSupportedException extends AuthenticationException {
    }
}
