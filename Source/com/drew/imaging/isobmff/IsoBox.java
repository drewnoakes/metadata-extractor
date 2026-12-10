/*
 * Copyright 2002-2019 Drew Noakes and contributors
 *
 *    Licensed under the Apache License, Version 2.0 (the "License");
 *    you may not use this file except in compliance with the License.
 *    You may obtain a copy of the License at
 *
 *        http://www.apache.org/licenses/LICENSE-2.0
 *
 *    Unless required by applicable law or agreed to in writing, software
 *    distributed under the License is distributed on an "AS IS" BASIS,
 *    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *    See the License for the specific language governing permissions and
 *    limitations under the License.
 *
 * More information about this project is available at:
 *
 *    https://github.com/drewnoakes/metadata-extractor/
 *    https://github.com/drewnoakes/metadata-extractor
 */
package com.drew.imaging.isobmff;

import com.drew.lang.Charsets;
import com.drew.lang.SequentialReader;

import java.io.IOException;
import java.util.Arrays;

/**
 * Represents an ISO Base Media File Format (ISOBMFF) box header.
 * <p>
 * ISO/IEC 14496-12 section 4.2 defines the box structure:
 * <ul>
 *   <li>4 bytes: size (or 1 for large-size, 0 for EOF-terminated)</li>
 *   <li>4 bytes: type (fourCC)</li>
 *   <li>8 bytes: large size (only when size == 1)</li>
 *   <li>16 bytes: usertype UUID (only when type == "uuid")</li>
 * </ul>
 */
public final class IsoBox
{
    /**
     * Total size of the box in bytes including the header. A box that extends to the end of
     * its container has that size; one that extends to the end of input has -1.
     */
    public final long size;

    /**
     * Four-character box type code, decoded as ISO-8859-1 so that each character is one byte
     * of the header (QuickTime uses bytes such as 0xA9 in {@code \u00A9xyz}).
     */
    public final String type;

    /**
     * The four type bytes as a big-endian integer, for structures that store a number in the
     * type field (such as the key index of a QuickTime {@code ilst} entry).
     */
    public final int typeCode;

    /** 16-byte user-defined type for {@code uuid} boxes; {@code null} otherwise. */
    public final byte[] usertype;

    /** Byte count of the payload (data after the full header), or -1 if the box extends to the end of input. */
    public final long payloadSize;
    /** Position of the box's first header byte, as reported by the reader that was walked. */
    public final long offset;
    /** Position of the box's first payload byte, as reported by the reader that was walked. */
    public final long payloadOffset;

    final boolean extendsToEnd;

    IsoBox(SequentialReader reader, long containerEnd) throws IOException
    {
        this(reader, containerEnd, reader.getPosition(), readHeader(reader, containerEnd));
    }

    IsoBox(SequentialReader reader, long containerEnd, long offset, byte[] header) throws IOException
    {
        this.offset = offset;
        int headerSize = 8; // minimum: 4 (size field) + 4 (type field)

        long rawSize = (((header[0] & 0xFFL) << 24) | ((header[1] & 0xFF) << 16) | ((header[2] & 0xFF) << 8) | (header[3] & 0xFF));
        this.typeCode = ((header[4] & 0xFF) << 24) | ((header[5] & 0xFF) << 16) | ((header[6] & 0xFF) << 8) | (header[7] & 0xFF);
        this.type = new String(header, 4, 4, Charsets.ISO_8859_1);

        long resolvedSize;
        if (rawSize == 1) {
            requireBytes(reader, containerEnd, 8);
            resolvedSize = reader.getInt64();
            headerSize += 8;
            if (resolvedSize < headerSize)
                throw new IOException("Invalid large box size for type: " + type);
        } else if (rawSize == 0) {
            resolvedSize = containerEnd == -1 ? -1 : containerEnd - offset;
        } else {
            resolvedSize = rawSize;
        }
        this.size = resolvedSize;
        this.extendsToEnd = rawSize == 0;

        if ("uuid".equals(this.type)) {
            if (resolvedSize != -1 && resolvedSize - headerSize < 16)
                throw new IOException("Box size is too small for UUID header");
            requireBytes(reader, containerEnd, 16);
            this.usertype = reader.getBytes(16);
            headerSize += 16;
        } else {
            this.usertype = null;
        }

        this.payloadSize = (resolvedSize == -1) ? -1 : resolvedSize - headerSize;
        this.payloadOffset = offset + headerSize;
    }

    private static byte[] readHeader(SequentialReader reader, long containerEnd) throws IOException
    {
        requireBytes(reader, containerEnd, 8);
        byte[] header = new byte[8];
        header[0] = reader.getByte();
        reader.getBytes(header, 1, 7);
        return header;
    }

    private static void requireBytes(SequentialReader reader, long containerEnd, int count) throws IOException
    {
        if (containerEnd != -1 && containerEnd - reader.getPosition() < count)
            throw new IOException("Box header extends beyond its container");
    }

    /** Returns {@code true} if this is a {@code uuid} box whose usertype matches the given 16 bytes. */
    public boolean usertypeMatches(byte[] expected)
    {
        return usertype != null && Arrays.equals(usertype, expected);
    }
}
