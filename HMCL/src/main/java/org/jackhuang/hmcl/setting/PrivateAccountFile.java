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
package org.jackhuang.hmcl.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.jackhuang.hmcl.sao.SaoWindowsPrivatePaths;
import org.jackhuang.hmcl.util.io.IOUtils;
import org.jackhuang.hmcl.util.platform.OperatingSystem;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/// Protects the detached account stores with a key held outside portable launcher data.
@NotNullByDefault
final class PrivateAccountFile {
    /// Fixed envelope identifier for the authenticated OS-user-bound format.
    private static final String FORMAT = "nervegear-account-aes-gcm-1";

    /// Protects the small credential file from accidental large copies and allocations.
    private static final int MAX_FILE_BYTES = 16 * 1024 * 1024;

    /// Supplies keys and independent nonces.
    private static final SecureRandom RANDOM = new SecureRandom();

    /// The production key is kept in this operating system user's home directory.
    static final PrivateAccountFile SYSTEM = new PrivateAccountFile(
            Path.of(System.getProperty("user.home")).resolve(".nervegear-account-key"));

    /// Private state directory, independent of workspace and launcher home overrides.
    private final Path keyDirectory;

    /// Constructs a store with an explicit private key directory.
    PrivateAccountFile(Path keyDirectory) {
        this.keyDirectory = keyDirectory;
    }

    /// Returns the original JSON and whether it needs to be resealed after successful parsing.
    @NotNullByDefault
    record Loaded(JsonObject document, @Nullable String legacyJson) {
    }

    /// Reads an owned account file and decrypts the current envelope or returns the exact legacy content.
    Loaded load(Path file) throws IOException {
        String contents = new String(readProtected(file), StandardCharsets.UTF_8);
        JsonObject outer;
        try {
            outer = JsonParser.parseString(contents).getAsJsonObject();
        } catch (IllegalStateException failure) {
            throw new JsonParseException("Account private data is not an object", failure);
        }
        if (!outer.has("privateStorage")) return new Loaded(outer, contents);
        if (!isSealed(outer)) throw new IOException("Unsupported account private storage format");
        try {
            byte[] nonce = Base64.getDecoder().decode(outer.get("nonce").getAsString());
            byte[] ciphertext = Base64.getDecoder().decode(outer.get("ciphertext").getAsString());
            if (nonce.length != 12) throw new GeneralSecurityException("Invalid account-store nonce");
            byte[] plaintext = crypt(Cipher.DECRYPT_MODE, key(false), nonce, ciphertext);
            try {
                return new Loaded(JsonParser.parseString(new String(plaintext, StandardCharsets.UTF_8)).getAsJsonObject(), null);
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        } catch (GeneralSecurityException | RuntimeException failure) {
            // Authentication or format errors must not go through the ordinary malformed-file overwrite route.
            throw new IOException("Cannot open credentials for this OS user", failure);
        }
    }

    /// Saves the successfully parsed legacy record while keeping an encrypted recovery copy.
    void migrate(Path file, String original) throws IOException {
        if (!original.equals(new String(readProtected(file), StandardCharsets.UTF_8))) return;
        backup(file);
        save(file, original);
    }

    /// Preserves the complete prior data in an owner-only, user-encrypted backup.
    void backup(Path file) throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return;
        byte[] original = readProtected(file);
        byte[] protectedBytes = protectedBackup(original);
        for (int index = 1; index < Integer.MAX_VALUE; index++) {
            Path backup = file.resolveSibling(file.getFileName() + "." + index);
            if (Files.exists(backup, LinkOption.NOFOLLOW_LINKS)) continue;
            try {
                write(backup, protectedBytes, false);
                return;
            } catch (FileAlreadyExistsException collision) {
                // Another process preserved a backup first. Use the next available slot.
            }
        }
        throw new IOException("No account backup name available");
    }

    /// Protects old numbered account backups too, without requiring that old backup content can be parsed.
    void secureBackups(Path file) throws IOException {
        Path absolute = file.toAbsolutePath();
        Path parent = absolute.getParent();
        if (!Files.isDirectory(parent)) return;
        String prefix = absolute.getFileName() + ".";
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(parent, prefix + "*")) {
            for (Path candidate : entries) {
                if (!candidate.getFileName().toString().substring(prefix.length()).matches("[1-9][0-9]*")) continue;
                byte[] original = readProtected(candidate);
                byte[] protectedBytes = protectedBackup(original);
                if (protectedBytes != original) write(candidate, protectedBytes, true);
            }
        }
    }

    /// Stores a fresh encrypted JSON envelope before replacing the current file.
    void save(Path file, String json) throws IOException {
        write(file, seal(json.getBytes(StandardCharsets.UTF_8)), true);
    }

    /// Reuses sealed backup bytes exactly; encrypts legacy content even when it is malformed.
    private byte[] protectedBackup(byte[] bytes) throws IOException {
        try {
            if (isSealed(JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject())) return bytes;
        } catch (JsonParseException | IllegalStateException ignored) {
            // Preserve malformed backup bytes inside the new authenticated envelope.
        }
        return seal(bytes);
    }

    /// Identifies the versioned outer format separately from the legacy settings schema.
    private static boolean isSealed(JsonObject object) {
        @Nullable JsonElement format = object.get("privateStorage");
        return format != null && format.isJsonPrimitive() && FORMAT.equals(format.getAsString());
    }

    /// Encrypts one complete legacy-format payload under the system user's account key.
    private byte[] seal(byte[] plaintext) throws IOException {
        byte[] nonce = new byte[12];
        RANDOM.nextBytes(nonce);
        try {
            byte[] ciphertext = crypt(Cipher.ENCRYPT_MODE, key(true), nonce, plaintext);
            JsonObject outer = new JsonObject();
            outer.addProperty("privateStorage", FORMAT);
            outer.addProperty("nonce", Base64.getEncoder().encodeToString(nonce));
            outer.addProperty("ciphertext", Base64.getEncoder().encodeToString(ciphertext));
            byte[] bytes = outer.toString().getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_FILE_BYTES) throw new IOException("Account private data is too large");
            return bytes;
        } catch (GeneralSecurityException failure) {
            throw new IOException("Cannot protect credentials for this OS user", failure);
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    /// Serializes first creation across launcher processes and never replaces an existing key.
    private byte[] key(boolean create) throws IOException {
        synchronized (SYSTEM) {
            if (create) {
                try {
                    Files.createDirectory(keyDirectory);
                } catch (FileAlreadyExistsException alreadyExists) {
                    // Owner and file type are checked before the key directory is used.
                }
            }
            restrict(keyDirectory, true);
            Path key = keyDirectory.resolve("key");
            if (!create) return readKey(key);
            Path lockPath = keyDirectory.resolve("lock");
            if (Files.notExists(lockPath, LinkOption.NOFOLLOW_LINKS)) {
                try {
                    Files.createFile(lockPath);
                } catch (FileAlreadyExistsException alreadyExists) {
                    // Concurrent first launch created the lock.
                }
            }
            restrict(lockPath, false);
            try (FileChannel lockChannel = FileChannel.open(lockPath, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                 var lock = lockChannel.lock()) {
                if (Files.notExists(key, LinkOption.NOFOLLOW_LINKS)) {
                    byte[] generated = new byte[32];
                    RANDOM.nextBytes(generated);
                    try {
                        write(key, generated, false);
                    } finally {
                        Arrays.fill(generated, (byte) 0);
                    }
                }
                return readKey(key);
            }
        }
    }

    /// Opens the existing protected key and refuses partial or corrupt bytes.
    private static byte[] readKey(Path key) throws IOException {
        restrict(key, false);
        byte[] bytes = IOUtils.readFully(Files.newInputStream(key, LinkOption.NOFOLLOW_LINKS), 32);
        if (bytes.length != 32) throw new IOException("Invalid account storage key");
        return bytes;
    }

    /// Uses authenticated encryption and clears the working key bytes after use.
    private static byte[] crypt(int mode, byte[] key, byte[] nonce, byte[] contents) throws GeneralSecurityException {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(FORMAT.getBytes(StandardCharsets.US_ASCII));
            return cipher.doFinal(contents);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    /// Tightens permissions and verifies ownership before opening an existing file without following links.
    private static byte[] readProtected(Path file) throws IOException {
        restrict(file, false);
        return IOUtils.readFully(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS), MAX_FILE_BYTES);
    }

    /// Secures the empty staging file before putting any credential or key bytes into it.
    private static void write(Path file, byte[] bytes, boolean replace) throws IOException {
        Path path = file.toAbsolutePath().normalize();
        Path parent = path.getParent();
        Files.createDirectories(parent);
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            if (!replace) throw new FileAlreadyExistsException(path.toString());
            restrict(path, false);
        }

        Path temporary = Files.createTempFile(parent, ".account-store-", ".tmp");
        try {
            restrict(temporary, false);
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                ByteBuffer content = ByteBuffer.wrap(bytes);
                while (content.hasRemaining()) channel.write(content);
                channel.force(true);
            }
            if (replace) Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(temporary, path);
            restrict(path, false);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /// Enforces file type, current-user ownership and owner-only permissions on supported filesystems.
    private static void restrict(Path path, boolean directory) throws IOException {
        if (directory ? !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) : !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Account storage path must be an ordinary " + (directory ? "directory" : "file"));
        if (OperatingSystem.CURRENT_OS == OperatingSystem.WINDOWS) {
            SaoWindowsPrivatePaths.protect(path, directory);
            return;
        }
        @Nullable PosixFileAttributeView view = Files.getFileAttributeView(path, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) throw new IOException("Account storage requires owner-only file permissions");
        var owner = path.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(System.getProperty("user.name"));
        var attributes = view.readAttributes();
        if (!owner.equals(attributes.owner())) throw new IOException("Account storage belongs to a different OS user");
        if (!attributes.permissions().equals(PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------")))
            view.setPermissions(PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------"));
    }
}
