/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2026  huangyuhui <huanghongxun2008@126.com> and contributors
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

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.util.Timeout;
import org.glavo.url.WebURL;
import org.jackhuang.hmcl.download.DownloadCandidates;
import org.jackhuang.hmcl.util.io.NetworkUtils;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

/// Downloads profile textures over direct HTTP(S), using the same checked DNS answers for the actual connection.
@NotNullByDefault
final class ProfileTextureHttp {
    /// Leaves room for high-resolution custom textures while bounding encoded image bytes in memory.
    static final int MAX_TEXTURE_BYTES = 4 * 1024 * 1024;

    /// Limits redirect processing without changing the host, path or TLS identity of individual requests.
    private static final int MAX_REDIRECTS = 5;

    /// Shared direct client. No automatic redirect, proxy, cookie, authentication or content decoding is used.
    private static final CloseableHttpClient CLIENT = createClient();

    /// Utility class.
    private ProfileTextureHttp() {
    }

    /// Passes only public addresses from resolution to the actual socket connector.
    private static CloseableHttpClient createClient() {
        var manager = PoolingHttpClientConnectionManagerBuilder.create().setDnsResolver(new PublicDns())
                .setTlsSocketStrategy(ClientTlsStrategyBuilder.create().useSystemProperties().buildClassic())
                .setDefaultConnectionConfig(ConnectionConfig.custom().setConnectTimeout(Timeout.ofSeconds(10))
                        .setSocketTimeout(Timeout.ofSeconds(15)).build())
                .build();
        return HttpClients.custom().setConnectionManager(manager).disableRedirectHandling()
                .disableAutomaticRetries().disableCookieManagement().disableAuthCaching().disableContentCompression()
                .setDefaultRequestConfig(RequestConfig.custom().setConnectionRequestTimeout(Timeout.ofSeconds(15))
                        .setResponseTimeout(Timeout.ofSeconds(15)).build())
                .build();
    }

    /// Tries download-provider mirrors in order, applying the same address policy to each candidate.
    static byte[] download(DownloadCandidates candidates) throws IOException {
        IOException failure = new IOException("No public profile texture download succeeded");
        for (var candidate : candidates.getCandidates()) {
            @Nullable WebURL url = candidate.url();
            if (url == null) continue;
            try {
                return download(checkedUri(url.href()));
            } catch (IOException attempt) {
                failure.addSuppressed(attempt);
            }
        }
        throw failure;
    }

    /// Follows server redirects manually so every destination receives the same URL and DNS checks.
    private static byte[] download(URI original) throws IOException {
        URI uri = original;
        for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
            var request = new HttpGet(uri);
            request.setHeader("User-Agent", NetworkUtils.USER_AGENT);
            request.setHeader("Accept-Encoding", "identity");
            try (var response = CLIENT.executeOpen(null, request, null)) {
                try {
                    int status = response.getCode();
                    if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                        @Nullable Header location = response.getFirstHeader("Location");
                        if (location == null) throw new IOException("Profile texture redirect is missing a destination");
                        try {
                            uri = checkedUri(uri.resolve(location.getValue()).toString());
                        } catch (IllegalArgumentException malformed) {
                            throw new IOException("Invalid profile texture redirect", malformed);
                        }
                        continue;
                    }
                    @Nullable HttpEntity body = response.getEntity();
                    if (status != 200 || body == null || body.getContentLength() > MAX_TEXTURE_BYTES)
                        throw new IOException("Unusable profile texture response");
                    byte[] bytes = body.getContent().readNBytes(MAX_TEXTURE_BYTES + 1);
                    if (bytes.length > MAX_TEXTURE_BYTES) throw new IOException("Profile texture exceeds its byte limit");
                    return bytes;
                } finally {
                    // Discard the connection before Apache can drain an oversized or unread body.
                    request.cancel();
                }
            }
        }
        throw new IOException("Profile texture exceeded its redirect limit");
    }

    /// Requires absolute, credential-free HTTP(S) and checks numeric addresses even if the connector skips DNS.
    static URI checkedUri(String text) throws IOException {
        try {
            URI uri = URI.create(text);
            @Nullable String host = uri.getHost();
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || host == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                    || uri.getPort() == 0 || uri.getPort() > 65535 || uri.getRawAuthority().endsWith(":"))
                throw new IOException("Invalid profile texture URL");
            if ((host.indexOf(':') >= 0 || host.matches("[0-9.]+")) && !isPublic(InetAddress.getByName(host)))
                throw new IOException("Profile texture must use a public network address");
            return uri;
        } catch (IllegalArgumentException malformed) {
            throw new IOException("Invalid profile texture URL", malformed);
        }
    }

    /// Rejects local, private, shared, experimental, transition and documentation address blocks.
    static boolean isPublic(InetAddress address) {
        byte[] bytes = address.getAddress();
        int first = Byte.toUnsignedInt(bytes[0]);
        int second = Byte.toUnsignedInt(bytes[1]);
        int third = Byte.toUnsignedInt(bytes[2]);
        if (bytes.length == 4) {
            return first != 0 && first != 10 && first != 127 && first < 224
                    && !(first == 100 && second >= 64 && second <= 127)
                    && !(first == 169 && second == 254)
                    && !(first == 172 && second >= 16 && second <= 31)
                    && !(first == 192 && (second == 168 || second == 0 && (third == 0 || third == 2)
                    || second == 88 && third == 99))
                    && !(first == 198 && (second == 18 || second == 19 || second == 51 && third == 100))
                    && !(first == 203 && second == 0 && third == 113);
        }
        return bytes.length == 16 && (first & 0xe0) == 0x20
                && !(first == 0x20 && (second == 2 || second == 1 && (third < 2
                || third == 0x0d && Byte.toUnsignedInt(bytes[3]) == 0xb8)))
                && !(first == 0x3f && second == 0xff && (third & 0xf0) == 0);
    }

    /// Uses the system resolver and fails closed if any answer would leave the public Internet.
    @NotNullByDefault
    static final class PublicDns implements DnsResolver {
        /// Supplies the actual validated addresses that Apache will try to connect to.
        @Override
        public InetAddress @Unmodifiable [] resolve(String host) throws UnknownHostException {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            for (InetAddress address : addresses) {
                if (!isPublic(address)) throw new UnknownHostException("Profile texture host must resolve only to public addresses");
            }
            return addresses;
        }

        /// Keeps the requested HTTP and TLS hostname instead of performing reverse DNS.
        @Override
        public String resolveCanonicalHostname(String host) {
            return host;
        }
    }
}
