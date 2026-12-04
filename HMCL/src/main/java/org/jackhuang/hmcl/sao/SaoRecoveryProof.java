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
// 刀剑神域·誓约 启动器, a fork of Hello Minecraft! Launcher
package org.jackhuang.hmcl.sao;

import org.jetbrains.annotations.NotNullByDefault;

import java.util.regex.Pattern;

/// Recognizes the two forms accepted by ARGUS account recovery.
@NotNullByDefault
public final class SaoRecoveryProof {
    /// A mailbox recovery key or the six-digit code used by older launchers.
    private static final Pattern PROOF = Pattern.compile("ARGUS-[A-Za-z0-9_-]{43}|[0-9]{6}");

    /// Validation is static and stores no credentials.
    private SaoRecoveryProof() { }

    /// Checks the entire input after the caller has removed surrounding whitespace.
    public static boolean valid(CharSequence proof) {
        return PROOF.matcher(proof).matches();
    }
}
