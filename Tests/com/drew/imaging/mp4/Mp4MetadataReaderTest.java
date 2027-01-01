/*
 * Copyright 2002-2026 Drew Noakes and contributors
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
 *    https://github.com/drewnoakes/metadata-extractor
 */
package com.drew.imaging.mp4;

import com.drew.imaging.ImageMetadataReader;
import com.drew.lang.SequentialByteArrayReader;
import com.drew.lang.SequentialReader;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.mp4.Mp4Directory;
import org.junit.Test;

import java.io.ByteArrayInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class Mp4MetadataReaderTest
{
    private static final int FTYP_LENGTH = 16;
    private static final int MVHD_LENGTH = 108;
    private static final int NESTED_BOX_COUNT = 10000;
    private static final long TEST_TIME_SCALE = 600;
    private static final long TEST_DURATION = 1200;
    private static final int MVHD_PAYLOAD_LENGTH = 100;
    private static final int FREE_LENGTH = 16;
    private static final int NESTING_LIMIT = 100;

    @Test
    public void testDeeplyNestedBoxesReportErrorRatherThanOverflowingStack() throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(
            new ByteArrayInputStream(createDeeplyNestedBoxBytes()));

        Mp4Directory directory = metadata.getFirstDirectoryOfType(Mp4Directory.class);

        assertNotNull(directory);
        assertFalse(directory.hasErrors());
    }

    @Test
    public void testNormallyNestedBoxesAreStillParsed() throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(
            new ByteArrayInputStream(createMovieHeaderBytes()));

        Mp4Directory directory = metadata.getFirstDirectoryOfType(Mp4Directory.class);

        assertNotNull(directory);
        assertFalse(containsError(directory, "Box nesting too deep."));
        assertEquals(TEST_DURATION, (long)directory.getLong(Mp4Directory.TAG_DURATION));
        assertEquals(TEST_TIME_SCALE, (long)directory.getLong(Mp4Directory.TAG_TIME_SCALE));
    }

    @Test
    public void testPreferredVolumeUsesSignedFixedPoint() throws Exception
    {
        byte[] bytes = createMovieHeaderBytes();
        int volumeOffset = FTYP_LENGTH + 16 + 24;
        bytes[volumeOffset] = (byte)0xFF;
        bytes[volumeOffset + 1] = (byte)0x80;

        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        Mp4Directory directory = metadata.getFirstDirectoryOfType(Mp4Directory.class);

        assertNotNull(directory);
        assertEquals(-0.5, directory.getDouble(Mp4Directory.TAG_PREFERRED_VOLUME), 0.0);
    }

    @Test
    public void testReadMetadataFromSequentialReader() throws Exception
    {
        SequentialReader reader = new SequentialByteArrayReader(createMovieHeaderBytes());
        reader.setMotorolaByteOrder(false);

        Mp4Directory directory = Mp4MetadataReader.readMetadata(reader).getFirstDirectoryOfType(Mp4Directory.class);

        assertNotNull(directory);
        assertFalse(directory.hasErrors());
        assertEquals(TEST_DURATION, (long)directory.getLong(Mp4Directory.TAG_DURATION));
        assertEquals(TEST_TIME_SCALE, (long)directory.getLong(Mp4Directory.TAG_TIME_SCALE));
    }

    @Test
    public void testExtendedSizeMovieHeaderIsParsed() throws Exception
    {
        // 'moov' holding an 'mvhd' with a 64-bit size, at the end of the file
        byte[] bytes = new byte[FTYP_LENGTH + 8 + 16 + MVHD_PAYLOAD_LENGTH];
        writeFileType(bytes);
        writeBoxHeader(bytes, FTYP_LENGTH, 8 + 16 + MVHD_PAYLOAD_LENGTH, "moov");
        writeExtendedHeader(bytes, FTYP_LENGTH + 8, 16 + MVHD_PAYLOAD_LENGTH, "mvhd");
        writeMovieHeaderPayload(bytes, FTYP_LENGTH + 8 + 16);

        assertMovieHeaderParsed(bytes);
    }

    @Test
    public void testParsingResumesAfterSkippedExtendedSizeContainer() throws Exception
    {
        // 100 nested 'moov' boxs around a 101st with a 64-bit size, which is skipped for depth,
        // then a 'free' box and a regular 'moov'
        int chainLength = NESTING_LIMIT * 8 + 16;
        byte[] bytes = new byte[FTYP_LENGTH + chainLength + FREE_LENGTH + 8 + MVHD_LENGTH];
        writeFileType(bytes);
        int offset = FTYP_LENGTH;
        for (int i = 0; i < NESTING_LIMIT; i++, offset += 8) {
            writeBoxHeader(bytes, offset, chainLength - i * 8, "moov");
        }
        writeExtendedHeader(bytes, offset, 16, "moov");
        offset += 16;
        writeBoxHeader(bytes, offset, FREE_LENGTH, "free");
        offset += FREE_LENGTH;
        writeBoxHeader(bytes, offset, 8 + MVHD_LENGTH, "moov");
        writeBoxHeader(bytes, offset + 8, MVHD_LENGTH, "mvhd");
        writeMovieHeaderPayload(bytes, offset + 16);

        assertMovieHeaderParsed(bytes);
    }

    @Test
    public void testOversizedXtraKeyNameSizeReportsError() throws Exception
    {
        // 'udta' holding an 'Xtra' box whose only entry declares a 4 GiB key name
        byte[] bytes = new byte[FTYP_LENGTH + 8 + 8 + 16];
        writeFileType(bytes);
        writeBoxHeader(bytes, FTYP_LENGTH, 8 + 8 + 16, "udta");
        writeBoxHeader(bytes, FTYP_LENGTH + 8, 8 + 16, "Xtra");
        writeUInt32(bytes, FTYP_LENGTH + 16, 12);
        writeUInt32(bytes, FTYP_LENGTH + 20, 0xFFFFFFFFL);

        Mp4Directory directory = readMp4Directory(bytes);

        assertTrue(containsError(directory, "Xtra key name size too large."));
    }

    @Test
    public void testOversizedXtraValueSizeReportsError() throws Exception
    {
        Mp4Directory directory = readMp4Directory(createXtraMoodBytes(0xFFFFFFFFL));

        assertTrue(containsError(directory, "Xtra value size too large."));
    }

    @Test
    public void testXtraValueIsParsed() throws Exception
    {
        Mp4Directory directory = readMp4Directory(createXtraMoodBytes(6 + 4));

        assertFalse(containsError(directory, "Xtra value size too large."));
        assertEquals("Hi", directory.getString(Mp4Directory.TAG_MOOD));
    }

    @Test
    public void testOversizedItemListDataSizeReportsError() throws Exception
    {
        // 'udta' holding 'meta', then 'ilst', then a title entry whose 'data' box declares 4 GiB
        final int entryLength = 8 + 16;
        byte[] bytes = new byte[FTYP_LENGTH + 8 + 12 + 8 + entryLength];
        writeFileType(bytes);
        int offset = FTYP_LENGTH;
        writeBoxHeader(bytes, offset, 8 + 12 + 8 + entryLength, "udta");
        offset += 8;
        // Version and flags follow the 'meta' header
        writeBoxHeader(bytes, offset, 12 + 8 + entryLength, "meta");
        offset += 12;
        writeBoxHeader(bytes, offset, 8 + entryLength, "ilst");
        offset += 8;
        writeUInt32(bytes, offset, entryLength);
        writeUInt32(bytes, offset + 4, 0xA96E616DL); // "\u00A9nam"
        writeUInt32(bytes, offset + 8, 0xFFFFFFFFL);
        writeUInt32(bytes, offset + 12, 0x64617461L); // "data"

        Mp4Directory directory = readMp4Directory(bytes);

        assertTrue(containsError(directory, "Box extends beyond its container: data"));
        assertFalse(directory.containsTag(Mp4Directory.TAG_TITLE));
    }

    /**
     * Builds a file holding 'ftyp', then 'udta' containing an 'Xtra' box with one "WM/Mood" entry.
     * The entry has a single value of the declared size, backed by the UTF-16LE string "Hi".
     */
    private static byte[] createXtraMoodBytes(long valueSize)
    {
        final String keyName = "WM/Mood";
        final int entryLength = 8 + keyName.length() + 4 + 6 + 4;

        byte[] bytes = new byte[FTYP_LENGTH + 8 + 8 + entryLength];
        writeFileType(bytes);
        int offset = FTYP_LENGTH;
        writeBoxHeader(bytes, offset, 8 + 8 + entryLength, "udta");
        writeBoxHeader(bytes, offset + 8, 8 + entryLength, "Xtra");
        offset += 16;

        // The entry size, key name size and key name, then the number of values
        writeUInt32(bytes, offset, entryLength);
        writeUInt32(bytes, offset + 4, keyName.length());
        writeString(bytes, offset + 8, keyName);
        offset += 8 + keyName.length();
        writeUInt32(bytes, offset, 1);

        // The value size counts its own four bytes and the two-byte value type
        writeUInt32(bytes, offset + 4, valueSize);
        bytes[offset + 9] = 8;
        bytes[offset + 10] = 'H';
        bytes[offset + 12] = 'i';

        return bytes;
    }

    @Test
    public void testUuidBoxAboveTheBufferLimitIsReportedAndTheRestIsRead() throws Exception
    {
        // The 'uuid' reader takes the whole payload at once; the movie header reads its fields
        // from the stream.
        final int uuidLength = 8 + 16 + 200;
        byte[] movie = createMovieHeaderBytes();
        byte[] bytes = new byte[uuidLength + movie.length];
        writeFileType(bytes);
        writeBoxHeader(bytes, FTYP_LENGTH, uuidLength, "uuid");
        System.arraycopy(movie, FTYP_LENGTH, bytes, FTYP_LENGTH + uuidLength, movie.length - FTYP_LENGTH);

        Metadata limited = new Metadata();
        Mp4MetadataReader.compile(Mp4MetadataReader.ALL_READERS).withMaxBufferedPayload(128)
            .read(new ByteArrayInputStream(bytes), Mp4MetadataReader.newRoot(limited, null));

        Mp4Directory directory = limited.getFirstDirectoryOfType(Mp4Directory.class);
        assertNotNull(directory);
        assertEquals(Long.valueOf(TEST_DURATION), directory.getLongObject(Mp4Directory.TAG_DURATION));
        int errorCount = 0;
        boolean reported = false;
        for (Directory each : limited.getDirectories()) {
            errorCount += each.getErrorCount();
            reported |= containsError(each, "Error reading box 'uuid': payload of 200 bytes is larger than the 128 bytes that may be read into memory");
        }
        assertEquals(1, errorCount);
        assertTrue(reported);

        Metadata unlimited = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        assertFalse(unlimited.hasErrors());
    }

    private static Mp4Directory readMp4Directory(byte[] bytes) throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        Mp4Directory directory = metadata.getFirstDirectoryOfType(Mp4Directory.class);

        assertNotNull(directory);
        return directory;
    }

    /**
     * Builds a file in which each 'moov' box is nested within the previous one. Every box is
     * individually well formed, so only the nesting depth is abnormal.
     */
    private static byte[] createDeeplyNestedBoxBytes()
    {
        byte[] bytes = new byte[FTYP_LENGTH + NESTED_BOX_COUNT * 8];

        writeBoxHeader(bytes, 0, FTYP_LENGTH, "ftyp");
        writeString(bytes, 8, "isom");

        for (int i = 0; i < NESTED_BOX_COUNT; i++) {
            writeBoxHeader(bytes, FTYP_LENGTH + i * 8, (NESTED_BOX_COUNT - i) * 8, "moov");
        }

        return bytes;
    }

    /** Builds a conventionally nested file: 'ftyp', then 'moov' containing 'mvhd'. */
    private static byte[] createMovieHeaderBytes()
    {
        byte[] bytes = new byte[FTYP_LENGTH + 8 + MVHD_LENGTH];

        writeBoxHeader(bytes, 0, FTYP_LENGTH, "ftyp");
        writeString(bytes, 8, "isom");

        writeBoxHeader(bytes, FTYP_LENGTH, 8 + MVHD_LENGTH, "moov");
        writeBoxHeader(bytes, FTYP_LENGTH + 8, MVHD_LENGTH, "mvhd");

        // Version and flags occupy the first four payload bytes, then creation and modification
        // times, then the time scale and duration.
        writeUInt32(bytes, FTYP_LENGTH + 8 + 8 + 12, TEST_TIME_SCALE);
        writeUInt32(bytes, FTYP_LENGTH + 8 + 8 + 16, TEST_DURATION);

        return bytes;
    }

    private static void assertMovieHeaderParsed(byte[] bytes) throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        Mp4Directory directory = metadata.getFirstDirectoryOfType(Mp4Directory.class);

        assertNotNull(directory);
        assertEquals(Long.valueOf(TEST_DURATION), directory.getLongObject(Mp4Directory.TAG_DURATION));
        assertEquals(Long.valueOf(TEST_TIME_SCALE), directory.getLongObject(Mp4Directory.TAG_TIME_SCALE));
    }

    private static void writeFileType(byte[] bytes)
    {
        writeBoxHeader(bytes, 0, FTYP_LENGTH, "ftyp");
        writeString(bytes, 8, "isom");
    }

    /** Writes the 'mvhd' payload that follows its header: version and flags, two times, then the time scale and duration. */
    private static void writeMovieHeaderPayload(byte[] bytes, int offset)
    {
        writeUInt32(bytes, offset + 12, TEST_TIME_SCALE);
        writeUInt32(bytes, offset + 16, TEST_DURATION);
    }

    /** Writes a header whose size field is 1, followed by the real size as 64 bits. */
    private static void writeExtendedHeader(byte[] bytes, int offset, long size, String type)
    {
        writeBoxHeader(bytes, offset, 1, type);
        writeUInt32(bytes, offset + 8, size >> 32);
        writeUInt32(bytes, offset + 12, size);
    }

    /**
     * Both readers terminate their outermost loop by reading past the end of the stream, which
     * records an "End of data reached." error on every file, so tests check for the specific
     * error of interest rather than for the absence of all errors.
     */
    private static boolean containsError(Directory directory, String message)
    {
        for (String error : directory.getErrors()) {
            if (error.equals(message))
                return true;
        }
        return false;
    }

    private static void writeBoxHeader(byte[] bytes, int offset, long size, String type)
    {
        writeUInt32(bytes, offset, size);
        writeString(bytes, offset + 4, type);
    }

    private static void writeUInt32(byte[] bytes, int offset, long value)
    {
        bytes[offset] = (byte)(value >> 24);
        bytes[offset + 1] = (byte)(value >> 16);
        bytes[offset + 2] = (byte)(value >> 8);
        bytes[offset + 3] = (byte)value;
    }

    private static void writeString(byte[] bytes, int offset, String value)
    {
        for (int i = 0; i < value.length(); i++) {
            bytes[offset + i] = (byte)value.charAt(i);
        }
    }
}
