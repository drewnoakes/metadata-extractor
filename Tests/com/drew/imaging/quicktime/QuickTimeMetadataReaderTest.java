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
package com.drew.imaging.quicktime;

import com.drew.imaging.ImageMetadataReader;
import com.drew.lang.SequentialByteArrayReader;
import com.drew.lang.SequentialReader;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.mov.QuickTimeDirectory;
import com.drew.metadata.mov.media.QuickTimeVideoDirectory;
import com.drew.metadata.mov.metadata.QuickTimeMetadataDirectory;
import org.junit.Test;

import java.io.ByteArrayInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class QuickTimeMetadataReaderTest
{
    private static final int FTYP_LENGTH = 16;
    private static final int MVHD_LENGTH = 108;
    private static final int NESTED_ATOM_COUNT = 10000;
    private static final long TEST_TIME_SCALE = 600;
    private static final long TEST_DURATION = 1200;
    private static final int MVHD_PAYLOAD_LENGTH = 100;
    private static final int FREE_LENGTH = 16;
    private static final int NESTING_LIMIT = 100;
    private static final String ARTIST_KEY = "com.apple.quicktime.artist";
    private static final String SPATIAL_AGGRESSORS_SEEN_KEY = "com.apple.quicktime.spatial.aggressors-seen";

    /**
     * A 'moov' inside 'moov' has no registered path below it, so the walk passes the whole chain
     * as one box: no recursion, no error.
     */
    @Test
    public void testDeeplyNestedAtomsArePassedRatherThanOverflowingStack() throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(
            new ByteArrayInputStream(createDeeplyNestedAtomBytes()));

        QuickTimeDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeDirectory.class);

        assertNotNull(directory);
        assertEquals("qt  ", directory.getString(QuickTimeDirectory.TAG_MAJOR_BRAND));
        assertFalse(directory.getErrors().toString(), directory.hasErrors());
    }

    @Test
    public void testNormallyNestedAtomsAreStillParsed() throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(
            new ByteArrayInputStream(createMovieHeaderBytes()));

        QuickTimeDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeDirectory.class);

        assertNotNull(directory);
        assertFalse(directory.getErrors().toString(), directory.hasErrors());
        assertEquals(TEST_DURATION, (long)directory.getLong(QuickTimeDirectory.TAG_DURATION));
        assertEquals(TEST_TIME_SCALE, (long)directory.getLong(QuickTimeDirectory.TAG_TIME_SCALE));
    }

    @Test
    public void testPreferredVolumePreservesFraction() throws Exception
    {
        byte[] bytes = createMovieHeaderBytes();
        int volumeOffset = FTYP_LENGTH + 16 + 24;
        bytes[volumeOffset + 1] = (byte)0xFF;

        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        QuickTimeDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeDirectory.class);

        assertNotNull(directory);
        assertEquals(0.99609375, directory.getDouble(QuickTimeDirectory.TAG_PREFERRED_VOLUME), 0.0);
    }

    @Test
    public void testReadMetadataFromSequentialReader() throws Exception
    {
        SequentialReader reader = new SequentialByteArrayReader(createMovieHeaderBytes());
        reader.setMotorolaByteOrder(false);

        Metadata metadata = QuickTimeMetadataReader.readMetadata(reader);
        QuickTimeDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeDirectory.class);

        assertNotNull(directory);
        assertFalse(metadata.hasErrors());
        assertEquals(TEST_DURATION, (long)directory.getLong(QuickTimeDirectory.TAG_DURATION));
        assertEquals(TEST_TIME_SCALE, (long)directory.getLong(QuickTimeDirectory.TAG_TIME_SCALE));
    }

    @Test
    public void testExtendedSizeMovieHeaderIsParsed() throws Exception
    {
        // 'moov' holding an 'mvhd' with a 64-bit size, at the end of the file
        byte[] bytes = new byte[FTYP_LENGTH + 8 + 16 + MVHD_PAYLOAD_LENGTH];
        writeFileType(bytes);
        writeAtomHeader(bytes, FTYP_LENGTH, 8 + 16 + MVHD_PAYLOAD_LENGTH, "moov");
        writeExtendedHeader(bytes, FTYP_LENGTH + 8, 16 + MVHD_PAYLOAD_LENGTH, "mvhd");
        writeMovieHeaderPayload(bytes, FTYP_LENGTH + 8 + 16);

        assertMovieHeaderParsed(bytes);
    }

    @Test
    public void testParsingResumesAfterSkippedExtendedSizeContainer() throws Exception
    {
        // 100 nested 'moov' atoms around a 101st with a 64-bit size, which is skipped for depth,
        // then a 'free' atom and a regular 'moov'
        int chainLength = NESTING_LIMIT * 8 + 16;
        byte[] bytes = new byte[FTYP_LENGTH + chainLength + FREE_LENGTH + 8 + MVHD_LENGTH];
        writeFileType(bytes);
        int offset = FTYP_LENGTH;
        for (int i = 0; i < NESTING_LIMIT; i++, offset += 8) {
            writeAtomHeader(bytes, offset, chainLength - i * 8, "moov");
        }
        writeExtendedHeader(bytes, offset, 16, "moov");
        offset += 16;
        writeAtomHeader(bytes, offset, FREE_LENGTH, "free");
        offset += FREE_LENGTH;
        writeAtomHeader(bytes, offset, 8 + MVHD_LENGTH, "moov");
        writeAtomHeader(bytes, offset + 8, MVHD_LENGTH, "mvhd");
        writeMovieHeaderPayload(bytes, offset + 16);

        assertMovieHeaderParsed(bytes);
    }

    @Test
    public void testExtendedSizeUnknownAtomIsSkipped() throws Exception
    {
        // A 'free' atom with a 64-bit size, a regular 'free' atom, then a 'moov'
        byte[] bytes = new byte[FTYP_LENGTH + 16 + FREE_LENGTH + FREE_LENGTH + 8 + MVHD_LENGTH];
        writeFileType(bytes);
        int offset = FTYP_LENGTH;
        writeExtendedHeader(bytes, offset, 16 + FREE_LENGTH, "free");
        offset += 16 + FREE_LENGTH;
        writeAtomHeader(bytes, offset, FREE_LENGTH, "free");
        offset += FREE_LENGTH;
        writeAtomHeader(bytes, offset, 8 + MVHD_LENGTH, "moov");
        writeAtomHeader(bytes, offset + 8, MVHD_LENGTH, "mvhd");
        writeMovieHeaderPayload(bytes, offset + 16);

        assertMovieHeaderParsed(bytes);
    }

    @Test
    public void testSampleTableEntryCountDoesNotPresizeBeyondCap() throws Exception
    {
        // Each atom declares 0x7FFFFFFE entries but holds none
        for (String type : new String[]{"stts", "stsd"}) {
            Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(createVideoTrackBytes(type, 0x7FFFFFFE, new byte[0])));
            QuickTimeDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeDirectory.class);

            assertNotNull(directory);
            assertTrue(containsError(directory, "Error reading box '" + type + "': End of data reached."));
        }
    }

    @Test
    public void testVideoSampleDescriptionIsParsed() throws Exception
    {
        // Width and height follow 32 bytes of other fields in an 86-byte video sample description
        byte[] description = new byte[86];
        writeUInt32(description, 0, description.length);
        writeString(description, 4, "avc1");
        writeUInt32(description, 32, (640 << 16) | 480);

        QuickTimeVideoDirectory directory = readVideoDirectory(createVideoTrackBytes("stsd", 1, description));

        assertFalse(directory.hasErrors());
        assertEquals(640, directory.getInt(QuickTimeVideoDirectory.TAG_WIDTH));
        assertEquals(480, directory.getInt(QuickTimeVideoDirectory.TAG_HEIGHT));
    }

    @Test
    public void testOversizedIntegerMetadataValueReportsError() throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(
            new ByteArrayInputStream(createIntegerMetadataItemBytes(ARTIST_KEY, 22, new byte[] { 0, 0, 0, 1, 2 })));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);

        assertNotNull(directory);
        assertTrue(containsError(directory, "Integer size too large: 5"));
        assertFalse(directory.containsTag(QuickTimeMetadataDirectory.TAG_ARTIST));
    }

    @Test
    public void testIntegerMetadataValueIsParsed() throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(
            new ByteArrayInputStream(createIntegerMetadataItemBytes(ARTIST_KEY, 22, new byte[] { 1, 2 })));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);

        assertNotNull(directory);
        assertEquals(0x0102, directory.getInt(QuickTimeMetadataDirectory.TAG_ARTIST));
    }

    @Test
    public void testSignedIntegerMetadataValueIsParsed() throws Exception
    {
        // iPhone spatial videos store this key as a 4-byte signed integer (type 21)
        QuickTimeMetadataDirectory directory = readMetadataDirectory(
            createIntegerMetadataItemBytes(SPATIAL_AGGRESSORS_SEEN_KEY, 21, new byte[] { 0, 0, 0, 1 }));

        assertEquals(1, directory.getInt(QuickTimeMetadataDirectory.TAG_SPATIAL_AGGRESSORS_SEEN));
    }

    @Test
    public void testShortSignedIntegerMetadataValueIsSignExtended() throws Exception
    {
        QuickTimeMetadataDirectory directory = readMetadataDirectory(
            createIntegerMetadataItemBytes(SPATIAL_AGGRESSORS_SEEN_KEY, 21, new byte[] { (byte)0xFF, (byte)0xFE }));

        assertEquals(-2, directory.getInt(QuickTimeMetadataDirectory.TAG_SPATIAL_AGGRESSORS_SEEN));
    }

    @Test
    public void testEightByteSignedIntegerMetadataValueIsParsed() throws Exception
    {
        QuickTimeMetadataDirectory directory = readMetadataDirectory(
            createIntegerMetadataItemBytes(SPATIAL_AGGRESSORS_SEEN_KEY, 21, new byte[] { (byte)0xFF, 0, 0, 0, 0, 0, 0, 1 }));

        assertEquals(0xFF00000000000001L, directory.getLong(QuickTimeMetadataDirectory.TAG_SPATIAL_AGGRESSORS_SEEN));
    }

    @Test
    public void testInvalidSignedIntegerMetadataSizeReportsError() throws Exception
    {
        QuickTimeMetadataDirectory directory = readMetadataDirectory(
            createIntegerMetadataItemBytes(SPATIAL_AGGRESSORS_SEEN_KEY, 21, new byte[] { 0, 0, 0, 0, 1 }));

        assertTrue(containsError(directory, "Invalid signed integer size: 5"));
        assertFalse(directory.containsTag(QuickTimeMetadataDirectory.TAG_SPATIAL_AGGRESSORS_SEEN));
    }

    private static QuickTimeMetadataDirectory readMetadataDirectory(byte[] bytes) throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);
        assertNotNull(directory);
        return directory;
    }

    @Test
    public void testITunesItemWithCopyrightSignIsRead() throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(createITunesTitleBytes("Title")));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);

        assertNotNull(directory);
        assertEquals("Title", directory.getString(0x044C));
    }

    /**
     * Builds a file holding 'ftyp', then a 'meta' atom with an 'mdir' handler and an 'ilst' whose
     * one item, '\u00A9nam', holds the title in a 'data' atom.
     */
    private static byte[] createITunesTitleBytes(String title)
    {
        final int handlerLength = 33;
        final int dataLength = 8 + 8 + title.length();
        final int itemLength = 8 + dataLength;

        byte[] bytes = new byte[FTYP_LENGTH + 8 + handlerLength + 8 + itemLength];
        writeFileType(bytes);
        int offset = FTYP_LENGTH;
        writeAtomHeader(bytes, offset, bytes.length - FTYP_LENGTH, "meta");
        offset += 8;

        writeAtomHeader(bytes, offset, handlerLength, "hdlr");
        writeString(bytes, offset + 16, "mdir");
        offset += handlerLength;

        writeAtomHeader(bytes, offset, 8 + itemLength, "ilst");
        offset += 8;
        writeAtomHeader(bytes, offset, itemLength, "\u00A9nam");
        offset += 8;

        // The type indicator (1: UTF-8) and locale precede the value
        writeAtomHeader(bytes, offset, dataLength, "data");
        writeUInt32(bytes, offset + 8, 1);
        writeString(bytes, offset + 16, title);

        return bytes;
    }

    /**
     * Builds a file holding 'ftyp', then a 'meta' atom with an 'mdta' handler, one key, and one
     * 'ilst' item whose 'data' atom has the given type indicator and value bytes.
     */
    private static byte[] createIntegerMetadataItemBytes(String key, int dataType, byte[] value)
    {
        final int handlerLength = 33;
        final int keysLength = 8 + 8 + 8 + key.length();
        final int dataLength = 8 + 8 + value.length;

        byte[] bytes = new byte[FTYP_LENGTH + 8 + handlerLength + keysLength + 8 + 8 + dataLength];
        writeFileType(bytes);
        int offset = FTYP_LENGTH;
        writeAtomHeader(bytes, offset, bytes.length - FTYP_LENGTH, "meta");
        offset += 8;

        // Version and flags, then the component type, precede the component subtype
        writeAtomHeader(bytes, offset, handlerLength, "hdlr");
        writeString(bytes, offset + 16, "mdta");
        offset += handlerLength;

        // Version and flags, the entry count, then each key's size, namespace and name
        writeAtomHeader(bytes, offset, keysLength, "keys");
        writeUInt32(bytes, offset + 12, 1);
        writeUInt32(bytes, offset + 16, 8 + key.length());
        writeString(bytes, offset + 20, "mdta");
        writeString(bytes, offset + 24, key);
        offset += keysLength;

        // The item's type is the one-based index of its key
        writeAtomHeader(bytes, offset, 8 + 8 + dataLength, "ilst");
        writeUInt32(bytes, offset + 8, 8 + dataLength);
        writeUInt32(bytes, offset + 12, 1);
        offset += 16;

        // The type indicator and locale precede the value
        writeAtomHeader(bytes, offset, dataLength, "data");
        writeUInt32(bytes, offset + 8, dataType);
        System.arraycopy(value, 0, bytes, offset + 16, value.length);

        return bytes;
    }

    /**
     * Builds a file in which each 'moov' atom is nested within the previous one. Every atom is
     * individually well formed, so only the nesting depth is abnormal.
     */
    private static byte[] createDeeplyNestedAtomBytes()
    {
        byte[] bytes = new byte[FTYP_LENGTH + NESTED_ATOM_COUNT * 8];

        writeAtomHeader(bytes, 0, FTYP_LENGTH, "ftyp");
        writeString(bytes, 8, "qt  ");

        for (int i = 0; i < NESTED_ATOM_COUNT; i++) {
            writeAtomHeader(bytes, FTYP_LENGTH + i * 8, (NESTED_ATOM_COUNT - i) * 8, "moov");
        }

        return bytes;
    }

    /** Builds a conventionally nested file: 'ftyp', then 'moov' containing 'mvhd'. */
    private static byte[] createMovieHeaderBytes()
    {
        byte[] bytes = new byte[FTYP_LENGTH + 8 + MVHD_LENGTH];

        writeAtomHeader(bytes, 0, FTYP_LENGTH, "ftyp");
        writeString(bytes, 8, "qt  ");

        writeAtomHeader(bytes, FTYP_LENGTH, 8 + MVHD_LENGTH, "moov");
        writeAtomHeader(bytes, FTYP_LENGTH + 8, MVHD_LENGTH, "mvhd");

        // Version and flags occupy the first four payload bytes, then creation and modification
        // times, then the time scale and duration.
        writeUInt32(bytes, FTYP_LENGTH + 8 + 8 + 12, TEST_TIME_SCALE);
        writeUInt32(bytes, FTYP_LENGTH + 8 + 8 + 16, TEST_DURATION);

        return bytes;
    }

    /**
     * Builds 'moov/trak/mdia' holding a 'vide' handler, then 'minf/stbl' holding one atom of the
     * given type with its entry count followed by {@code entries}.
     */
    private static byte[] createVideoTrackBytes(String type, long entryCount, byte[] entries)
    {
        int hdlrLength = 33;
        int tableLength = 16 + entries.length;
        int stblLength = 8 + tableLength;
        int minfLength = 8 + stblLength;
        int mdiaLength = 8 + hdlrLength + minfLength;
        int trakLength = 8 + mdiaLength;
        int moovLength = 8 + trakLength;

        byte[] bytes = new byte[FTYP_LENGTH + moovLength];
        writeFileType(bytes);
        int offset = FTYP_LENGTH;
        writeAtomHeader(bytes, offset, moovLength, "moov");
        writeAtomHeader(bytes, offset += 8, trakLength, "trak");
        writeAtomHeader(bytes, offset += 8, mdiaLength, "mdia");
        // Version and flags, component type and subtype, 12 reserved bytes, then an empty name
        writeAtomHeader(bytes, offset += 8, hdlrLength, "hdlr");
        writeString(bytes, offset + 12, "mhlr");
        writeString(bytes, offset + 16, "vide");
        writeAtomHeader(bytes, offset += hdlrLength, minfLength, "minf");
        writeAtomHeader(bytes, offset += 8, stblLength, "stbl");
        // Version and flags, then the entry count
        writeAtomHeader(bytes, offset += 8, tableLength, type);
        writeUInt32(bytes, offset + 12, entryCount);
        System.arraycopy(entries, 0, bytes, offset + 16, entries.length);

        return bytes;
    }

    private static QuickTimeVideoDirectory readVideoDirectory(byte[] bytes) throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        QuickTimeVideoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeVideoDirectory.class);

        assertNotNull(directory);
        return directory;
    }

    private static void assertMovieHeaderParsed(byte[] bytes) throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        QuickTimeDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeDirectory.class);

        assertNotNull(directory);
        assertEquals(Long.valueOf(TEST_DURATION), directory.getLongObject(QuickTimeDirectory.TAG_DURATION));
        assertEquals(Long.valueOf(TEST_TIME_SCALE), directory.getLongObject(QuickTimeDirectory.TAG_TIME_SCALE));
    }

    private static void writeFileType(byte[] bytes)
    {
        writeAtomHeader(bytes, 0, FTYP_LENGTH, "ftyp");
        writeString(bytes, 8, "qt  ");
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
        writeAtomHeader(bytes, offset, 1, type);
        writeUInt32(bytes, offset + 8, size >> 32);
        writeUInt32(bytes, offset + 12, size);
    }

    private static void writeAtomHeader(byte[] bytes, int offset, long size, String type)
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

    private static boolean containsError(Directory directory, String message)
    {
        for (String error : directory.getErrors()) {
            if (error.equals(message))
                return true;
        }
        return false;
    }
}
