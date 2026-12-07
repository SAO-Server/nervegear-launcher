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

import java.io.IOException;
import java.net.InetAddress;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Checks texture route validation in memory, without making HTTP requests.
@NotNullByDefault
class ProfileTextureHttpTest {
    /// Accepts ordinary HTTPS and refuses URL syntax outside the allowed transport.
    @Test void checksAbsoluteCredentialFreeUrls() throws Exception {
        assertEquals("textures.example.com", ProfileTextureHttp.checkedUri("https://textures.example.com/skin.png").getHost());
        for (String invalid : List.of("file:///skin.png", "https://user@example.com/skin.png", "https://example.com:0/skin.png")) {
            assertThrows(IOException.class, () -> ProfileTextureHttp.checkedUri(invalid));
        }
    }

    /// Protects local, non-routable and mapped addresses without rejecting ordinary public dual-stack endpoints.
    @Test void checksIpv4AndIpv6AddressClasses() throws Exception {
        for (String address : List.of("127.0.0.1", "10.0.0.1", "100.64.1.1", "169.254.1.1", "172.16.2.3",
                "192.168.1.2", "::1", "fe80::1", "fd00::1", "::ffff:192.168.1.3", "2001:db8::1")) {
            assertFalse(ProfileTextureHttp.isPublic(InetAddress.getByName(address)), address);
        }
        assertTrue(ProfileTextureHttp.isPublic(InetAddress.getByName("8.8.8.8")));
        assertTrue(ProfileTextureHttp.isPublic(InetAddress.getByName("2606:4700::1111")));
    }
}
