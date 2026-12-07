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
package org.jackhuang.hmcl.util.io;

import kala.compress.archivers.tar.TarUtils;
import org.jetbrains.annotations.NotNullByDefault;

import java.io.BufferedInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.zip.ZipException;

/// Resource limits for archive inspection and expansion shared by launcher import paths.
@NotNullByDefault
public final class ArchiveLimits {
    /// Text, icons and other entries deliberately materialized in heap.
    public static final int METADATA_BYTES = 16 * 1024 * 1024;

    /// Total data an archive may extract to disk. Several ordinary modpacks fit within this limit.
    public static final long EXPANDED_BYTES = 32L * 1024 * 1024 * 1024;

    /// Maximum decompressed bytes for one streamed entry, including bundled game archives.
    private static final long ENTRY_BYTES = 16L * 1024 * 1024 * 1024;

    /// Metadata budgets applied before archive libraries allocate their ZIP indexes.
    private static final int CENTRAL_BYTES = 48 * 1024 * 1024;

    /// Maximum number of central directory entries.
    public static final int ENTRY_COUNT = 150_000;

    /// Bounds the number of directory nodes an archive may need even when all paths have different parents.
    public static final int PATH_COMPONENT_COUNT = 500_000;

    /// Minimum expansion at which a highly compressed member is rejected.
    private static final long RATIO_THRESHOLD = 64L * 1024 * 1024;

    /// Maximum expansion ratio for large compressed entries.
    private static final int EXPANSION_RATIO = 256;

    /// Utility class.
    private ArchiveLimits() {
    }

    /// Validates the index ahead of an archive open that cannot reuse the same channel.
    public static void checkZip(Path path) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(path)) {
            checkZip(channel);
        }
    }

    /// Bounds ZIP and ZIP64 directory bytes, real entry count and name lengths before indexing.
    static void checkZip(SeekableByteChannel channel) throws IOException {
        long length = channel.size();
        if (length < 22) throw new ZipException("Invalid ZIP archive");
        int tailLength = (int) Math.min(length, 22 + 65535);
        ByteBuffer tail = readAt(channel, length - tailLength, tailLength);
        int end = tailLength - 22;
        while (end >= 0 && (tail.getInt(end) != 0x06054b50
                || end + 22 + unsignedShort(tail, end + 20) != tailLength)) end--;
        if (end < 0) throw new ZipException("ZIP directory is missing");
        if (tail.getInt(end + 4) != 0) throw new ZipException("Multi-disk ZIP archives are unsupported");

        long directoryEnd = length - tailLength + end;
        long entries = unsignedShort(tail, end + 10);
        long directorySize = Integer.toUnsignedLong(tail.getInt(end + 12));
        long directoryOffset = Integer.toUnsignedLong(tail.getInt(end + 16));
        if (directoryEnd >= 20) {
            ByteBuffer locator = readAt(channel, directoryEnd - 20, 20);
            if (locator.getInt(0) == 0x07064b50) {
                long offset = locator.getLong(8);
                if (locator.getInt(4) != 0 || locator.getInt(16) != 1 || offset < 0 || offset > directoryEnd - 76)
                    throw new ZipException("Invalid ZIP64 directory location");
                ByteBuffer zip64 = readAt(channel, offset, 56);
                long zip64Data = zip64.getLong(4);
                if (zip64.getInt(0) != 0x06064b50 || zip64Data < 44 || zip64Data != directoryEnd - 32 - offset
                        || zip64.getLong(16) != 0 || zip64.getLong(24) != zip64.getLong(32))
                    throw new ZipException("Invalid ZIP64 directory");
                directoryEnd = offset;
                entries = zip64.getLong(32);
                directorySize = zip64.getLong(40);
                directoryOffset = zip64.getLong(48);
            } else if (entries != unsignedShort(tail, end + 8)) {
                throw new ZipException("ZIP directory entry counts differ");
            }
        }
        if (entries < 0 || entries > ENTRY_COUNT || directorySize < 0 || directorySize > CENTRAL_BYTES
                || directoryOffset < 0 || directoryOffset > directoryEnd - directorySize)
            throw new ZipException("ZIP directory exceeds its resource limit");

        channel.position(directoryEnd - directorySize);
        // Leave the underlying archive channel open for the ZIP reader that follows this preflight.
        InputStream central = new BufferedInputStream(Channels.newInputStream(channel), 32 * 1024);
        byte[] header = new byte[46];
        ByteBuffer fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        long remaining = directorySize;
        int remainingComponents = PATH_COMPONENT_COUNT;
        for (long count = 0; count < entries; count++) {
            if (remaining < header.length || central.readNBytes(header, 0, header.length) != header.length
                    || fields.getInt(0) != 0x02014b50)
                throw new ZipException("Invalid ZIP central directory entry");
            int name = unsignedShort(fields, 28);
            int variable = name + unsignedShort(fields, 30) + unsignedShort(fields, 32);
            remaining -= header.length + variable;
            if (name < 1 || name > 4096 || remaining < 0) throw new ZipException("ZIP entry exceeds its metadata limit");
            int components = 1;
            for (int i = 0; i < name; i++) {
                if (central.read() == '/') components++;
            }
            remainingComponents = remainingPathComponents(components, remainingComponents);
            central.skipNBytes(variable - name);
        }
        if (remaining != 0) {
            if (remaining < 6 || central.readNBytes(header, 0, 6) != 6 || fields.getInt(0) != 0x05054b50
                    || remaining != 6 + unsignedShort(fields, 4))
                throw new ZipException("ZIP directory contains undeclared entries");
        }
        channel.position(0);
    }

    /// Preflights TAR counts and GNU/PAX metadata before the TAR library indexes entry objects.
    public static void checkTar(Path path) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(path)) {
            long length = channel.size();
            if (length > EXPANDED_BYTES) throw new IOException("TAR archive exceeds its size limit");
            byte[] header = new byte[512];
            ByteBuffer buffer = ByteBuffer.wrap(header);
            int entries = 0;
            int extensions = 0;
            long metadata = 0;
            long position = 0;
            while (position < length) {
                channel.position(position);
                buffer.clear();
                while (buffer.hasRemaining()) {
                    if (channel.read(buffer) < 0) throw new IOException("Truncated TAR header");
                }
                boolean empty = true;
                for (byte value : header) {
                    if (value != 0) {
                        empty = false;
                        break;
                    }
                }
                if (empty) return;
                if (++entries > ENTRY_COUNT || !TarUtils.verifyCheckSum(header))
                    throw new IOException("Invalid or oversized TAR index");
                long size;
                try {
                    size = entrySize(TarUtils.parseOctalOrBinary(header, 124, 12), -1, length);
                } catch (IllegalArgumentException malformed) {
                    throw new IOException("Invalid TAR entry size", malformed);
                }
                int type = header[156];
                if (type == 'L' || type == 'K' || type == 'x' || type == 'X' || type == 'g') {
                    metadata += size;
                    if (++extensions > 8 || size > 65536 || metadata > CENTRAL_BYTES)
                        throw new IOException("TAR metadata exceeds its size limit");
                } else {
                    extensions = 0;
                }
                position += header.length + ((size + 511) & ~511L);
                if (position > length) throw new IOException("Truncated TAR payload");
            }
        }
    }

    /// Charges a decoded path against the same component limit used for the ZIP central directory.
    public static int remainingPathComponents(String path, int remaining) throws IOException {
        if (path.length() > 4096) throw new IOException("Archive entry path exceeds its length limit");
        int components = 1;
        for (int i = 0; i < path.length(); i++) {
            if (path.charAt(i) == '/') components++;
        }
        return remainingPathComponents(components, remaining);
    }

    /// Checks both individual path depth and total path components.
    private static int remainingPathComponents(int components, int remaining) throws ZipException {
        if (components > 65 || components > remaining) throw new ZipException("Archive path count exceeds its resource limit");
        return remaining - components;
    }

    /// Sets an expansion budget without consuming the last 64 MiB of a temporary or destination volume.
    public static long availableDisk(Path directory) throws IOException {
        return Math.max(0, Files.getFileStore(directory).getUsableSpace() - RATIO_THRESHOLD);
    }

    /// Caps gzip TAR spooling by available disk, absolute expansion and its compressed size.
    public static long compressedTarBudget(Path source, Path temporary) throws IOException {
        long compressed = Math.min(Files.size(source), EXPANDED_BYTES);
        return Math.min(availableDisk(temporary), Math.min(EXPANDED_BYTES, Math.max(RATIO_THRESHOLD, compressed * EXPANSION_RATIO)));
    }

    /// Reads fixed-size little-endian ZIP structures without allocating based on archive fields.
    private static ByteBuffer readAt(SeekableByteChannel channel, long position, int length) throws IOException {
        ByteBuffer result = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        channel.position(position);
        while (result.hasRemaining()) {
            if (channel.read(result) < 0) throw new ZipException("Truncated ZIP directory");
        }
        return result;
    }

    /// Reads a ZIP unsigned 16-bit field.
    private static int unsignedShort(ByteBuffer buffer, int offset) {
        return Short.toUnsignedInt(buffer.getShort(offset));
    }

    /// Validates a member's declared bounds. Actual read/copy lengths must still be checked.
    public static long entrySize(long size, long compressed, long remaining) throws IOException {
        if (size < 0 || size > ENTRY_BYTES || size > remaining
                || size > RATIO_THRESHOLD && compressed >= 0 && compressed < (size + EXPANSION_RATIO - 1) / EXPANSION_RATIO)
            throw new IOException("Archive entry exceeds its expansion limit");
        return size;
    }

    /// Enforces an exact member length even when a caller reads it as a stream.
    public static InputStream checkedEntry(InputStream input, long size) {
        return new EntryStream(input, size);
    }

    /// Counts actual decompressed bytes without retaining them in heap.
    @NotNullByDefault
    private static final class EntryStream extends FilterInputStream {
        /// Number of declared bytes still available to the caller.
        private long remaining;

        /// Takes ownership of the archive stream and its byte allowance.
        private EntryStream(InputStream input, long size) {
            super(input);
            remaining = size;
        }

        /// Reads one byte, verifying the declared boundary.
        @Override
        public int read() throws IOException {
            int value = in.read();
            if (value < 0 && remaining == 0) return -1;
            if (value < 0 || remaining == 0) throw new IOException("Archive entry size does not match its data");
            remaining--;
            return value;
        }

        /// Allows a one-byte overflow check without returning the extra byte to the caller.
        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, bytes.length);
            if (length == 0) return 0;
            if (remaining == 0) return read();
            int count = in.read(bytes, offset, (int) Math.min(length, remaining));
            if (count < 0) throw new IOException("Archive entry size does not match its data");
            remaining -= count;
            return count;
        }

        /// Advances only within the declared entry.
        @Override
        public long skip(long count) throws IOException {
            long skipped = in.skip(Math.min(count, remaining));
            remaining -= skipped;
            return skipped;
        }

        /// An extraction budget cannot be reset.
        @Override
        public boolean markSupported() {
            return false;
        }

        /// Does not retain a mark on the underlying stream.
        @Override
        public void mark(int readLimit) {
        }

        /// Refuses to rewind the read budget.
        @Override
        public void reset() throws IOException {
            throw new IOException("Checked archive streams cannot be reset");
        }
    }

    /// Copies only within the expansion budget and reports the actual length.
    public static long copy(InputStream input, OutputStream output, long maximumBytes) throws IOException {
        long copied = 0;
        byte[] buffer = new byte[32 * 1024];
        while (true) {
            int count = input.read(buffer, 0, (int) Math.min(buffer.length, maximumBytes - copied + 1));
            if (count < 0) return copied;
            if (count > maximumBytes - copied) throw new IOException("Expanded archive exceeds its size limit");
            output.write(buffer, 0, count);
            copied += count;
        }
    }

    /// Checks a streamed entry before exposing a completed file to its caller.
    public static void copyEntry(InputStream input, OutputStream output, long expectedBytes) throws IOException {
        if (copy(input, output, expectedBytes) != expectedBytes) throw new IOException("Archive entry size does not match its data");
    }
}
