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
 *    https://github.com/drewnoakes/metadata-extractor
 */
package com.drew.imaging.mp4;

import com.drew.imaging.isobmff.IsoBoxReader;
import com.drew.imaging.isobmff.IsoInput;
import com.drew.imaging.quicktime.QuickTimeMetadataReader;
import com.drew.lang.ByteArrayReader;
import com.drew.lang.KeyValuePair;
import com.drew.lang.Rational;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.Tag;
import com.drew.metadata.mov.QuickTimeDirectory;
import com.drew.metadata.mov.metadata.QuickTimeLivePhotoDirectory;
import com.drew.metadata.mov.metadata.QuickTimeMetadataDirectory;
import com.drew.metadata.mp4.Mp4Directory;
import com.drew.metadata.mp4.media.Mp4HintDirectory;
import com.drew.metadata.mp4.media.Mp4MediaDirectory;
import com.drew.metadata.mp4.media.Mp4MetaDirectory;
import com.drew.metadata.mp4.media.Mp4SoundDirectory;
import com.drew.metadata.mp4.media.Mp4SubtitleDirectory;
import com.drew.metadata.mp4.media.Mp4TextDirectory;
import com.drew.metadata.mp4.media.Mp4TimecodeDirectory;
import com.drew.metadata.mp4.media.Mp4VideoDirectory;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** The readers MP4 and QuickTime files share, on synthetic boxes. */
public class Mp4ReadersTest
{
    /** Seconds from 1904 to the Unix epoch, the base of the formats' times. */
    private static final long EPOCH_1904 = 2082844800L;

    @Test
    public void testKeysAndValuesFillTheMetadataDirectory() throws Exception
    {
        // 1: a string; 22: an integer of 2 bytes; 23: a float; 22 with 5 bytes is too large
        byte[] meta = box("meta",
            handler("mdta"),
            box("keys", int32(0), int32(4), key("com.apple.quicktime.make"), key("com.apple.quicktime.rating.user"),
                key("com.apple.quicktime.direction.facing"), key("com.apple.quicktime.direction.motion")),
            box("ilst",
                box(int32(1), box("data", int32(1), int32(0), ascii("Apple"))),
                box(int32(2), box("data", int32(22), int32(0), int16(0x0102))),
                box(int32(3), box("data", int32(23), int32(0), ByteBuffer.allocate(4).putFloat(26.5f).array())),
                box(int32(4), box("data", int32(22), int32(0), new byte[] {0, 0, 0, 1, 2})),
                box(int32(5), box("data", int32(1), int32(0), ascii("no key for this index")))));
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", meta))));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);
        assertNotNull(directory);
        assertEquals("Apple", directory.getString(QuickTimeMetadataDirectory.TAG_MAKE));
        assertEquals(0x0102, directory.getInt(QuickTimeMetadataDirectory.getTagType("com.apple.quicktime.rating.user")));
        assertEquals(26.5f, directory.getFloat(QuickTimeMetadataDirectory.getTagType("com.apple.quicktime.direction.facing")), 0f);
        assertFalse(directory.containsTag(QuickTimeMetadataDirectory.getTagType("com.apple.quicktime.direction.motion")));
        assertEquals(3, directory.getTagCount());
        assertEquals(1, directory.getErrorCount());
        assertEquals("Integer size too large: 5", directory.getErrors().iterator().next());
    }

    @Test
    public void testMetadataArrayValuesRespectTheBufferLimit()
    {
        int oversizedTag = QuickTimeMetadataDirectory.getTagType("com.apple.quicktime.direction.facing");
        int smallTag = QuickTimeMetadataDirectory.getTagType("com.apple.quicktime.direction.motion");
        byte[] meta = box("meta", handler("mdta"),
            box("keys", int32(0), int32(2), key("com.apple.quicktime.direction.facing"), key("com.apple.quicktime.direction.motion")),
            box("ilst",
                box(int32(1), box("data", int32(30), int32(0), new byte[20])),
                box(int32(2), box("data", int32(30), int32(0), int32(-1), int32(0x01020304)))));
        byte[] bytes = concat(ftyp("qt  "), box("moov", meta));
        Metadata metadata = new Metadata();
        Mp4MetadataReader.compile(Mp4MetadataReader.ALL_READERS).withMaxBufferedPayload(16)
            .read(new ByteArrayInputStream(bytes), Mp4MetadataReader.newRoot(metadata, null));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);
        assertNotNull(directory);
        assertFalse(directory.containsTag(oversizedTag));
        assertArrayEquals(new int[] {-1, 0x01020304}, directory.getIntArray(smallTag));

        Mp4Directory movie = metadata.getFirstDirectoryOfType(Mp4Directory.class);
        assertEquals(1, movie.getErrorCount());
        assertEquals("Error reading box 'data': payload of 20 bytes is larger than the 16 bytes that may be read into memory",
            movie.getErrors().iterator().next());
    }

    @Test
    public void testITunesListFillsTheMetadataDirectory() throws Exception
    {
        // 'udta/meta' is a FullBox, unlike QuickTime's 'moov/meta'
        byte[] meta = box("meta", int32(0),
            handler("mdir"),
            box("ilst", box("aART", box("data", int32(1), int32(0), ascii("The Artist")))));
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("isom"), box("moov", box("udta", meta)))));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);
        assertNotNull(directory);
        Integer tag = QuickTimeMetadataDirectory.getTagType("aART");
        assertNotNull(tag);
        assertEquals("The Artist", directory.getString(tag));
        assertNoErrors(metadata);
    }

    @Test
    public void testITunesValuesRespectTheBufferLimit() throws Exception
    {
        byte[] ilst = box("ilst",
            box("covr", box("data", int32(0), int32(0), new byte[20])),
            box("aART", box("data", int32(0), int32(0), new byte[20])),
            box("xid ", box("data", int32(1), int32(0), new byte[20])),
            box("tmpo", box("data", int32(21), int32(0), int16(120))));
        byte[] meta = box("meta", int32(0), handler("mdir"), ilst);
        byte[] bytes = concat(ftyp("M4A "), box("moov", box("udta", meta)));
        Metadata metadata = new Metadata();
        Mp4MetadataReader.compile(Mp4MetadataReader.ALL_READERS).withMaxBufferedPayload(16)
            .read(new ByteArrayInputStream(bytes), Mp4MetadataReader.newRoot(metadata, null));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);
        assertNotNull(directory);
        assertFalse(directory.containsTag(tag("covr")));
        assertFalse(directory.containsTag(tag("aART")));
        assertFalse(directory.containsTag(tag("xid ")));
        assertEquals(Integer.valueOf(120), directory.getObject(tag("tmpo")));

        Mp4Directory movie = metadata.getFirstDirectoryOfType(Mp4Directory.class);
        assertEquals(3, movie.getErrorCount());
        for (String error : movie.getErrors())
            assertEquals("Error reading box 'data': payload of 20 bytes is larger than the 16 bytes that may be read into memory", error);
    }

    @Test
    public void testKeysWithoutATagAreKeptByName() throws Exception
    {
        // a vendor's text, a float, an integer and a binary value, which is left out; then a key with a tag
        byte[] meta = box("meta",
            handler("mdta"),
            box("keys", int32(0), int32(5), key("com.android.version"), key("com.example.score"), key("com.example.count"),
                key("com.example.blob"), key("com.apple.quicktime.make")),
            box("ilst",
                box(int32(1), box("data", int32(1), int32(0), ascii("14"))),
                box(int32(2), box("data", int32(23), int32(0), ByteBuffer.allocate(4).putFloat(0.75f).array())),
                box(int32(3), box("data", int32(21), int32(0), int16(0xFFFE))),
                box(int32(4), box("data", int32(13), int32(0), new byte[] {1, 2, 3})),
                box(int32(5), box("data", int32(1), int32(0), ascii("Apple")))));
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", meta))));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);
        assertNotNull(directory);
        @SuppressWarnings("unchecked")
        List<KeyValuePair> pairs = (List<KeyValuePair>) directory.getObject(QuickTimeMetadataDirectory.TAG_OTHER_KEYS);
        assertNotNull(pairs);
        assertEquals(3, pairs.size());
        assertEquals("com.android.version", pairs.get(0).getKey());
        assertEquals("14", pairs.get(0).getValue().toString());
        assertEquals("com.android.version: 14\ncom.example.score: 0.75\ncom.example.count: -2",
            directory.getDescription(QuickTimeMetadataDirectory.TAG_OTHER_KEYS));
        assertEquals("Other Keys", directory.getTagName(QuickTimeMetadataDirectory.TAG_OTHER_KEYS));
        assertEquals("Apple", directory.getString(QuickTimeMetadataDirectory.TAG_MAKE));
        assertEquals(2, directory.getTagCount());
        assertNoErrors(metadata);
    }

    @Test
    public void testATagKnowsTheKeyItIsReadFrom() throws Exception
    {
        byte[] meta = box("meta", handler("mdta"), box("keys", int32(0), int32(1), key("com.apple.quicktime.make")),
            box("ilst", box(int32(1), box("data", int32(1), int32(0), ascii("Apple")))));
        byte[] list = box("meta", int32(0), handler("mdir"), box("ilst", box("\u00A9nam", box("data", int32(1), int32(0), ascii("Title")))));
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", meta, box("udta", list)))));

        List<String> keys = new ArrayList<String>();
        for (QuickTimeMetadataDirectory directory : metadata.getDirectoriesOfType(QuickTimeMetadataDirectory.class)) {
            for (Tag tag : directory.getTags())
                keys.add(QuickTimeMetadataDirectory.getKey(tag.getTagType()) + "=" + tag.getDescription());
        }
        assertEquals("[com.apple.quicktime.make=Apple, \u00A9nam=Title]", keys.toString());
        assertEquals(Integer.valueOf(QuickTimeMetadataDirectory.TAG_MAKE), QuickTimeMetadataDirectory.getTagType("com.apple.quicktime.make"));
        assertNull(QuickTimeMetadataDirectory.getKey(QuickTimeMetadataDirectory.TAG_OTHER_KEYS));
        assertNull(QuickTimeMetadataDirectory.getKey(QuickTimeDirectory.TAG_MAJOR_BRAND));
    }

    @Test
    public void testOnlyKeysAreKeptByName() throws Exception
    {
        // an iTunes-style list names its values by atom types, not by keys
        byte[] list = box("meta", int32(0), handler("mdir"), box("ilst", box("zzzz", box("data", int32(1), int32(0), ascii("text")))));
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("M4A "), box("moov", box("udta", list)))));
        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);
        assertNotNull(directory);
        assertEquals(0, directory.getTagCount());

        // without a key that has no tag, there is no list
        byte[] keys = box("meta", handler("mdta"), box("keys", int32(0), int32(1), key("com.apple.quicktime.make")),
            box("ilst", box(int32(1), box("data", int32(1), int32(0), ascii("Apple")))));
        metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", keys))));
        assertFalse(metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class).containsTag(QuickTimeMetadataDirectory.TAG_OTHER_KEYS));
        assertNoErrors(metadata);
    }

    @Test
    public void testIntegersOfAFixedSizeAndDoublesAreRead() throws Exception
    {
        String[] keys = {"make", "model", "software", "rating.user", "direction.facing", "direction.motion", "displayname", "pixeldensity", "location.role"};
        byte[][] entries = new byte[keys.length][];
        for (int i = 0; i < keys.length; i++)
            entries[i] = key("com.apple.quicktime." + keys[i]);
        byte[] meta = box("meta",
            handler("mdta"),
            box("keys", int32(0), int32(keys.length), concat(entries)),
            box("ilst",
                box(int32(1), box("data", int32(65), int32(0), new byte[] {(byte) 0xFE})),
                box(int32(2), box("data", int32(66), int32(0), int16(0xFFFE))),
                box(int32(3), box("data", int32(67), int32(0), int32(0xFFFFFFFEL))),
                box(int32(4), box("data", int32(74), int32(0), int32(0xFFFFFFFFL), int32(0xFFFFFFFEL))),
                box(int32(5), box("data", int32(75), int32(0), new byte[] {(byte) 0xFE})),
                box(int32(6), box("data", int32(76), int32(0), int16(0xFFFE))),
                box(int32(7), box("data", int32(77), int32(0), int32(0xFFFFFFFEL))),
                box(int32(8), box("data", int32(78), int32(0), int32(1), int32(2))),
                box(int32(9), box("data", int32(24), int32(0), ByteBuffer.allocate(8).putDouble(-26.125).array()))));
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", meta))));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);
        assertNotNull(directory);
        assertEquals(Integer.valueOf(-2), directory.getObject(tag("com.apple.quicktime.make")));
        assertEquals(Integer.valueOf(-2), directory.getObject(tag("com.apple.quicktime.model")));
        assertEquals(Integer.valueOf(-2), directory.getObject(tag("com.apple.quicktime.software")));
        assertEquals(Long.valueOf(-2), directory.getObject(tag("com.apple.quicktime.rating.user")));
        assertEquals(Integer.valueOf(0xFE), directory.getObject(tag("com.apple.quicktime.direction.facing")));
        assertEquals(Integer.valueOf(0xFFFE), directory.getObject(tag("com.apple.quicktime.direction.motion")));
        assertEquals(Long.valueOf(0xFFFFFFFEL), directory.getObject(tag("com.apple.quicktime.displayname")));
        assertEquals(Long.valueOf(0x100000002L), directory.getObject(tag("com.apple.quicktime.pixeldensity")));
        assertEquals(Double.valueOf(-26.125), directory.getObject(tag("com.apple.quicktime.location.role")));
        assertNoErrors(metadata);
    }

    @Test
    public void testAValueThatIsNotAsLongAsItsTypeIsReported() throws Exception
    {
        byte[] meta = box("meta",
            handler("mdta"),
            box("keys", int32(0), int32(3), key("com.apple.quicktime.make"), key("com.apple.quicktime.model"), key("com.apple.quicktime.software")),
            box("ilst",
                box(int32(1), box("data", int32(66), int32(0), int32(1))),
                box(int32(2), box("data", int32(78), int32(0), int32(1))),
                box(int32(3), box("data", int32(24), int32(0), int32(1)))));
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", meta))));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);
        assertNotNull(directory);
        assertEquals(0, directory.getTagCount());
        assertEquals("[Invalid size of a value of type 66: 4, Invalid size of a value of type 78: 4, Invalid size of a value of type 24: 4]",
            directory.getErrors().toString());
    }

    @Test
    public void testITunesValuesAreReadByTheirType() throws Exception
    {
        byte[] ilst = box("ilst",
            box("trkn", box("data", int32(0), int32(0), int16(0), int16(3), int16(12), int16(0))),
            box("disk", box("data", int32(0), int32(0), int16(0), int16(1), int16(2))),
            box("gnre", box("data", int32(0), int32(0), int16(18))),
            box("cpil", box("data", int32(21), int32(0), new byte[] {1})),
            box("tmpo", box("data", int32(21), int32(0), int16(120))),
            box("plID", box("data", int32(21), int32(0), int32(1), int32(2))),
            box("covr", box("data", int32(13), int32(0), new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF})),
            box("©day", box("data", int32(1), int32(0), "2005 \u00e9t\u00e9".getBytes(StandardCharsets.UTF_8))),
            box("xid ", box("data", int32(1), int32(0), ascii("Label:isrc:USABC0500001"))));
        byte[] meta = box("meta", int32(0), handler("mdir"), ilst);
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("M4A "), box("moov", box("udta", meta)))));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);
        assertNotNull(directory);
        assertArrayEquals(new int[] {3, 12}, directory.getIntArray(tag("trkn")));
        assertEquals("3 12", directory.getDescription(tag("trkn")));
        assertArrayEquals(new int[] {1, 2}, directory.getIntArray(tag("disk")));
        assertEquals(Integer.valueOf(18), directory.getObject(tag("gnre")));
        assertEquals(Integer.valueOf(1), directory.getObject(tag("cpil")));
        assertEquals(Integer.valueOf(120), directory.getObject(tag("tmpo")));
        assertEquals(Long.valueOf(0x100000002L), directory.getObject(tag("plID")));
        assertArrayEquals(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}, directory.getByteArray(tag("covr")));
        assertEquals("2005 \u00e9t\u00e9", directory.getString(tag("©day")));
        assertEquals("Label:isrc:USABC0500001", directory.getString(tag("xid ")));
        assertEquals("Vendor Identifier", directory.getTagName(tag("xid ")));
        assertNoErrors(metadata);
    }

    @Test
    public void testITunesValuesWithoutATypeAreReadByTheirAtom() throws Exception
    {
        // an implicit type: flags and IDs are integers, artwork is its bytes, anything else is text as before
        byte[] ilst = box("ilst",
            box("cpil", box("data", int32(0), int32(0), new byte[] {1})),
            box("tmpo", box("data", int32(0), int32(0), int16(120))),
            box("cnID", box("data", int32(0), int32(0), int32(0xFFFFFFFE))),
            box("covr", box("data", int32(0), int32(0), new byte[] {(byte) 0x89, 'P', 'N', 'G'})),
            box("trkn", box("data", int32(0), int32(0), int16(0), int16(3))),
            box("©nam", box("data", int32(0), int32(0), ascii("Title"))));
        byte[] meta = box("meta", int32(0), handler("mdir"), ilst);
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("M4A "), box("moov", box("udta", meta)))));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);
        assertNotNull(directory);
        assertEquals(Integer.valueOf(1), directory.getObject(tag("cpil")));
        assertEquals(Integer.valueOf(120), directory.getObject(tag("tmpo")));
        assertEquals(Long.valueOf(0xFFFFFFFEL), directory.getObject(tag("cnID")));
        assertArrayEquals(new byte[] {(byte) 0x89, 'P', 'N', 'G'}, directory.getByteArray(tag("covr")));
        // too short for a number and a count: left as it was read before
        assertTrue(directory.getObject(tag("trkn")) instanceof String);
        assertEquals("Title", directory.getString(tag("©nam")));
        assertNoErrors(metadata);
    }

    @Test
    public void testAnITunesIntegerOfAnInvalidSizeIsReported() throws Exception
    {
        byte[] ilst = box("ilst", box("tmpo", box("data", int32(21), int32(0), new byte[] {0, 0, 120})), box("cpil", box("data", int32(21), int32(0), new byte[5])));
        byte[] meta = box("meta", int32(0), handler("mdir"), ilst);
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("M4A "), box("moov", box("udta", meta)))));

        QuickTimeMetadataDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class);
        assertNotNull(directory);
        assertEquals(Integer.valueOf(120), directory.getObject(tag("tmpo")));
        assertFalse(directory.containsTag(tag("cpil")));
        assertEquals("[Invalid signed integer size: 5]", directory.getErrors().toString());
    }

    private static int tag(String key)
    {
        Integer tag = QuickTimeMetadataDirectory.getTagType(key);
        assertNotNull(key, tag);
        return tag;
    }

    @Test
    public void testAMetaWithAnotherHandlerAddsNoDirectory() throws Exception
    {
        byte[] meta = box("meta", handler("xxxx"), box("ilst", box(int32(1), box("data", int32(1), int32(0), ascii("x")))));
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", meta))));

        assertNull(metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class));
        assertNoErrors(metadata);
    }

    @Test
    public void testTheHandlerChoosesTheMediaDirectoryAndTheMediaHeaderDatesIt() throws Exception
    {
        long creation = EPOCH_1904 + 86400;
        // 300 frames in 6000 ticks at a time scale of 600: 30 frames per second
        byte[] video = box("trak", box("mdia",
            mediaHeader(creation, creation + 60, 600, 6000),
            handler("vide"),
            box("minf", box("stbl",
                box("stts", int32(0), int32(2), int32(100), int32(20), int32(200), int32(20))))));
        byte[] sound = box("trak", box("mdia",
            mediaHeader(creation, creation + 60, 44100, 441000),
            handler("soun"),
            box("minf", box("stbl", box("stts", int32(0), int32(1), int32(441000), int32(1))))));
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", video, sound))));

        Mp4VideoDirectory videoDirectory = metadata.getFirstDirectoryOfType(Mp4VideoDirectory.class);
        assertNotNull(videoDirectory);
        assertEquals(86400 * 1000L, videoDirectory.getDate(Mp4MediaDirectory.TAG_CREATION_TIME).getTime());
        assertEquals(30f, videoDirectory.getFloat(Mp4VideoDirectory.TAG_FRAME_RATE), 0f);

        Mp4SoundDirectory soundDirectory = metadata.getFirstDirectoryOfType(Mp4SoundDirectory.class);
        assertNotNull(soundDirectory);
        assertEquals(44100d, soundDirectory.getDouble(Mp4SoundDirectory.TAG_AUDIO_SAMPLE_RATE), 0d);
        assertNoErrors(metadata);
    }

    @Test
    public void testTheLanguageIsReadFromPackedLettersAndFromAMacintoshCode() throws Exception
    {
        // 'deu' as three packed letters, 11 (Japanese) and 0 (English) as Macintosh codes, then two that name no language
        int[] codes = {(4 << 10) | (5 << 5) | 21, 11, 0, 0x7FFF, 100};
        String[] handlers = {"vide", "soun", "text", "sbtl", "hint"};
        byte[][] tracks = new byte[codes.length][];
        for (int i = 0; i < codes.length; i++) {
            byte[] mdhd = box("mdhd", int32(0), int32(EPOCH_1904), int32(EPOCH_1904), int32(600), int32(600), int16(codes[i]), int16(0));
            tracks[i] = box("trak", box("mdia", mdhd, handler(handlers[i])));
        }
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", tracks))));

        assertEquals("deu", metadata.getFirstDirectoryOfType(Mp4VideoDirectory.class).getString(Mp4MediaDirectory.TAG_LANGUAGE_CODE));
        assertEquals("jpn", metadata.getFirstDirectoryOfType(Mp4SoundDirectory.class).getString(Mp4MediaDirectory.TAG_LANGUAGE_CODE));
        assertEquals("eng", metadata.getFirstDirectoryOfType(Mp4TextDirectory.class).getString(Mp4MediaDirectory.TAG_LANGUAGE_CODE));
        assertFalse(metadata.getFirstDirectoryOfType(Mp4SubtitleDirectory.class).containsTag(Mp4MediaDirectory.TAG_LANGUAGE_CODE));
        assertFalse(metadata.getFirstDirectoryOfType(Mp4HintDirectory.class).containsTag(Mp4MediaDirectory.TAG_LANGUAGE_CODE));
        assertNoErrors(metadata);
    }

    @Test
    public void testEachTrackIsDatedFromItsOwnMediaHeader() throws Exception
    {
        long first = EPOCH_1904 + 1000;
        long second = EPOCH_1904 + 2000;
        // the first track has 'mdhd' before 'hdlr', the second after it, the third has none
        byte[] video = box("trak", box("mdia", mediaHeader(first, first, 600, 600), handler("vide")));
        byte[] sound = box("trak", box("mdia", handler("soun"), mediaHeader(second, second, 48000, 48000),
            box("minf", box("stbl", box("stts", int32(0), int32(1), int32(48000), int32(1))))));
        byte[] text = box("trak", box("mdia", handler("text")));
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", video, sound, text))));

        assertEquals(1000 * 1000L, metadata.getFirstDirectoryOfType(Mp4VideoDirectory.class).getDate(Mp4MediaDirectory.TAG_CREATION_TIME).getTime());
        Mp4SoundDirectory soundDirectory = metadata.getFirstDirectoryOfType(Mp4SoundDirectory.class);
        assertEquals(2000 * 1000L, soundDirectory.getDate(Mp4MediaDirectory.TAG_CREATION_TIME).getTime());
        assertEquals(48000d, soundDirectory.getDouble(Mp4SoundDirectory.TAG_AUDIO_SAMPLE_RATE), 0d);
        assertNull(metadata.getFirstDirectoryOfType(Mp4TextDirectory.class).getDate(Mp4MediaDirectory.TAG_CREATION_TIME));
        assertNoErrors(metadata);
    }

    @Test
    public void testTheHandlerChoosesTheDirectoryOfTimecodeTextAndSubtitleTracks() throws Exception
    {
        byte[] tcmi = box("tcmi", int32(0), int16(1), int16(0x0001), int16(12), int16(0), int16(1), int16(2), int16(3), int16(4), int16(5), int16(6), new byte[] {5}, ascii("Arial"));
        byte[] timecode = box("trak", box("mdia", mediaHeader(EPOCH_1904, EPOCH_1904, 600, 600), handler("tmcd"),
            box("minf", box("gmhd", box("tmcd", tcmi)), box("stbl",
                box("stsd", int32(0), int32(1), box("tmcd", new byte[8], int32(0), int32(0x0003), int32(600), int32(20), new byte[] {30, 0}))))));
        byte[] text = box("trak", box("mdia", handler("text"), box("minf", box("stbl",
            box("stsd", int32(0), int32(1), box("text", new byte[8], int32(0x0002), int32(1), int16(1), int16(2), int16(3),
                new byte[8], new byte[8], int16(21), int16(0x0002), new byte[3], int16(4), int16(5), int16(6), new byte[] {4}, ascii("Font")))))));
        byte[] subtitle = box("trak", box("mdia", handler("sbtl"), box("minf", box("stbl",
            box("stsd", int32(0), int32(1), box("tx3g", new byte[8], int32(0x40000000), new byte[6], new byte[8], new byte[4],
                int16(7), new byte[] {1, 12}, new byte[] {1, 2, (byte) 240, (byte) 255}))))));
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", timecode, text, subtitle))));

        Mp4TimecodeDirectory timecodeDirectory = metadata.getFirstDirectoryOfType(Mp4TimecodeDirectory.class);
        assertNotNull(timecodeDirectory);
        assertTrue(timecodeDirectory.getBoolean(Mp4TimecodeDirectory.TAG_DROP_FRAME));
        assertTrue(timecodeDirectory.getBoolean(Mp4TimecodeDirectory.TAG_24_HOUR_MAX));
        assertFalse(timecodeDirectory.getBoolean(Mp4TimecodeDirectory.TAG_COUNTER));
        assertEquals("Bold", timecodeDirectory.getString(Mp4TimecodeDirectory.TAG_TEXT_FACE));
        assertEquals(12, timecodeDirectory.getInt(Mp4TimecodeDirectory.TAG_TEXT_SIZE));
        assertEquals("Arial", timecodeDirectory.getString(Mp4TimecodeDirectory.TAG_FONT_NAME));

        Mp4TextDirectory textDirectory = metadata.getFirstDirectoryOfType(Mp4TextDirectory.class);
        assertNotNull(textDirectory);
        assertTrue(textDirectory.getBoolean(Mp4TextDirectory.TAG_AUTO_SCALE));
        assertEquals("Center", textDirectory.getString(Mp4TextDirectory.TAG_JUSTIFICATION));
        assertEquals(21, textDirectory.getInt(Mp4TextDirectory.TAG_FONT_NUMBER));
        assertEquals("Italic", textDirectory.getString(Mp4TextDirectory.TAG_FONT_FACE));
        assertEquals("Font", textDirectory.getString(Mp4TextDirectory.TAG_NAME));

        Mp4SubtitleDirectory subtitleDirectory = metadata.getFirstDirectoryOfType(Mp4SubtitleDirectory.class);
        assertNotNull(subtitleDirectory);
        assertTrue(subtitleDirectory.getBoolean(Mp4SubtitleDirectory.TAG_SOME_SAMPLES_FORCED));
        assertFalse(subtitleDirectory.getBoolean(Mp4SubtitleDirectory.TAG_ALL_SAMPLES_FORCED));
        assertEquals(7, subtitleDirectory.getInt(Mp4SubtitleDirectory.TAG_FONT_IDENTIFIER));
        assertEquals("Bold", subtitleDirectory.getString(Mp4SubtitleDirectory.TAG_FONT_FACE));
        assertEquals(12, subtitleDirectory.getInt(Mp4SubtitleDirectory.TAG_FONT_SIZE));
        assertArrayEquals(new int[] {1, 2, 240, 255}, subtitleDirectory.getIntArray(Mp4SubtitleDirectory.TAG_FOREGROUND_COLOR));
        assertNoErrors(metadata);
    }

    @Test
    public void testTheStillImageTimeOfALivePhotoIsTheEmptyEditBeforeItsSample() throws Exception
    {
        // the still image track: one sample, placed at 880 of 600 ticks a second by the empty edit before it
        byte[] file = concat(ftyp("qt  "), box("moov", movieHeader(600), metadataTrack(editList(880, -1, 1, 0), 1, stillImageEntry())));

        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(file));
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertNotNull(directory);
        Rational time = directory.getRational(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TIME);
        assertNotNull(time);
        assertEquals(880, time.getNumerator());
        assertEquals(600, time.getDenominator());
        assertEquals("1.467 seconds", directory.getDescription(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TIME));
        assertEquals(1, directory.getTagCount());
        assertTrue(directory.getParent() instanceof Mp4Directory);
        assertNotNull(metadata.getFirstDirectoryOfType(Mp4MetaDirectory.class));
        assertNoErrors(metadata);
    }

    @Test
    public void testTheQuickTimeReaderGivesTheStillImageTimeToo() throws Exception
    {
        byte[] file = concat(ftyp("qt  "), box("moov", movieHeader(600), metadataTrack(editList(880, -1, 1, 0), 1, stillImageEntry())));

        Metadata metadata = QuickTimeMetadataReader.readMetadata(new ByteArrayInputStream(file));
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertNotNull(directory);
        assertEquals("1.467 seconds", directory.getDescription(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TIME));
        assertSame(metadata.getFirstDirectoryOfType(QuickTimeDirectory.class), directory.getParent());
        assertNoErrors(metadata);
    }

    @Test
    public void testTheStillImageTimeIsReadWhereverTheEditListLies() throws Exception
    {
        // 'edts' after 'mdia', its durations of 64 bits, and the media data ahead of 'moov' as Apple writes it
        byte[] elst = box("elst", int32(1 << 24), int32(2),
            int32(0), int32(880), int32(-1), int32(-1), int32(0x10000),
            int32(0), int32(1), int32(0), int32(0), int32(0x10000));
        byte[] stbl = box("stbl",
            box("stts", int32(0), int32(1), int32(1), int32(1)),
            box("stsd", int32(0), int32(1), stillImageEntry()));
        byte[] trak = box("trak",
            box("mdia", mediaHeader(EPOCH_1904, EPOCH_1904, 600, 1), handler("meta"), box("minf", stbl)), box("edts", elst));
        byte[] file = concat(ftyp("qt  "), box("mdat", new byte[64]), box("moov", trak, movieHeader(600)));

        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(file));
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertNotNull(directory);
        assertEquals(new Rational(880, 600), directory.getRational(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TIME));
        assertNoErrors(metadata);
    }

    @Test
    public void testAStillImageTrackWithoutAnEmptyEditIsTheFirstFrame() throws Exception
    {
        byte[] file = concat(ftyp("qt  "), box("moov", movieHeader(600), metadataTrack(editList(1, 0), 1, stillImageEntry())));

        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(file));
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertNotNull(directory);
        assertEquals("0.000 seconds", directory.getDescription(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TIME));
        assertNoErrors(metadata);
    }

    @Test
    public void testAStillImageTrackWithoutAnEditListIsTheFirstFrame() throws Exception
    {
        byte[] stbl = box("stbl", box("stsd", int32(0), int32(1), stillImageEntry()), box("stts", int32(0), int32(1), int32(1), int32(1)));
        byte[] trak = box("trak", box("mdia", mediaHeader(EPOCH_1904, EPOCH_1904, 600, 1), handler("meta"), box("minf", stbl)));

        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", trak))));
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertNotNull(directory);
        assertEquals(new Rational(0, 1), directory.getRational(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TIME));
        assertNoErrors(metadata);
    }

    @Test
    public void testAStillImageTrackWithSeveralSamplesGivesNoTime() throws Exception
    {
        byte[] file = concat(ftyp("qt  "), box("moov", movieHeader(600), metadataTrack(editList(880, -1, 2, 0), 2, stillImageEntry())));

        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(file));
        assertNull(metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class));
        assertNoErrors(metadata);
    }

    @Test
    public void testAnEmptyEditWithoutAMovieTimeScaleGivesNoTime() throws Exception
    {
        byte[] track = metadataTrack(editList(880, -1, 1, 0), 1, stillImageEntry());

        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", track))));
        assertNull(metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class));
        metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", movieHeader(0), track))));
        assertNull(metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class));
        assertNoErrors(metadata);
    }

    @Test
    public void testOnlyTheFirstSampleEntryOfATimedMetadataTrackNamesAStillImage() throws Exception
    {
        byte[] other = box("mebx", new byte[8], localKeys("com.apple.quicktime.detected-face", STILL_IMAGE_TIME + ".not"));
        byte[] otherKey = concat(ftyp("qt  "), box("moov", movieHeader(600), metadataTrack(editList(880, -1, 1, 0), 1, other)));
        assertNull(Mp4MetadataReader.readMetadata(new ByteArrayInputStream(otherKey)).getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class));

        byte[] second = concat(ftyp("qt  "), box("moov", movieHeader(600), metadataTrack(editList(880, -1, 1, 0), 1, other, stillImageEntry())));
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(second));
        assertNull(metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class));
        assertNoErrors(metadata);

        // the key among others of the first entry
        byte[] several = box("mebx", new byte[8], localKeys("com.apple.quicktime.live-photo-still-image-transform", STILL_IMAGE_TIME));
        byte[] file = concat(ftyp("qt  "), box("moov", movieHeader(600), metadataTrack(editList(880, -1, 1, 0), 1, several)));
        assertNotNull(Mp4MetadataReader.readMetadata(new ByteArrayInputStream(file)).getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class));
    }

    @Test
    public void testAVideoTrackIsNotAStillImageTrack() throws Exception
    {
        byte[] stbl = box("stbl", box("stsd", int32(0), int32(1), stillImageEntry()), box("stts", int32(0), int32(1), int32(1), int32(1)));
        byte[] trak = box("trak", box("edts", editList(880, -1, 1, 0)),
            box("mdia", mediaHeader(EPOCH_1904, EPOCH_1904, 600, 1), handler("vide"), box("minf", stbl)));

        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp("qt  "), box("moov", movieHeader(600), trak))));
        assertNull(metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class));
    }

    private static int indexOf(byte[] haystack, byte[] needle)
    {
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            int j = 0;
            while (j < needle.length && haystack[i + j] == needle[j])
                j++;
            if (j == needle.length)
                return i;
        }
        return -1;
    }

    @Test
    public void testTheTransformReaderAddsTheTransformOfTheStillImage() throws Exception
    {
        byte[] file = mediaDataFirst(transformEntry(), 1, stillImageSample(72));

        Metadata metadata = readWithTransform(IsoInput.of(new ByteArrayInputStream(file)));
        assertEquals(1, metadata.getDirectoriesOfType(QuickTimeLivePhotoDirectory.class).size());
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertEquals("1.467 seconds", directory.getDescription(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TIME));
        assertArrayEquals(TRANSFORM, (double[]) directory.getObject(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TRANSFORM), 0d);
        assertArrayEquals(new int[] {1920, 1440}, directory.getIntArray(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_REFERENCE_DIMENSIONS));
        assertEquals("1920 x 1440", directory.getDescription(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_REFERENCE_DIMENSIONS));
        assertNoErrors(metadata);
    }

    @Test
    public void testTheTransformIsReadByPositionToo() throws Exception
    {
        byte[] file = mediaDataFirst(transformEntry(), 1, stillImageSample(72));

        Metadata metadata = readWithTransform(IsoInput.of(new ByteArrayReader(file)));
        assertEquals(1, metadata.getDirectoriesOfType(QuickTimeLivePhotoDirectory.class).size());
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertEquals("1.467 seconds", directory.getDescription(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TIME));
        assertArrayEquals(TRANSFORM, (double[]) directory.getObject(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TRANSFORM), 0d);
        assertEquals("1920 x 1440", directory.getDescription(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_REFERENCE_DIMENSIONS));
        assertNoErrors(metadata);
    }

    @Test
    public void testTheTransformIsReadFromMediaDataAfterTheMovie() throws Exception
    {
        byte[] sample = stillImageSample(72);
        byte[] probe = concat(ftyp("qt  "), stillImageMovie(transformEntry(), 1, sample.length, 0));
        byte[] file = concat(ftyp("qt  "), stillImageMovie(transformEntry(), 1, sample.length, probe.length + 8), box("mdat", sample));

        Metadata metadata = readWithTransform(IsoInput.of(new ByteArrayInputStream(file)));
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertNotNull(directory);
        assertArrayEquals(TRANSFORM, (double[]) directory.getObject(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TRANSFORM), 0d);
        assertNoErrors(metadata);
    }

    @Test
    public void testTheTransformReaderMayComeBeforeTheDefaultReaders() throws Exception
    {
        byte[] file = mediaDataFirst(transformEntry(), 1, stillImageSample(72));
        List<IsoBoxReader> readers = new ArrayList<IsoBoxReader>();
        readers.add(Mp4MetadataReader.LIVE_PHOTO_TRANSFORM_READER);
        readers.addAll(Mp4MetadataReader.ALL_READERS);

        Metadata metadata = Mp4MetadataReader.readMetadata(IsoInput.of(new ByteArrayInputStream(file)), readers);
        assertEquals(1, metadata.getDirectoriesOfType(QuickTimeLivePhotoDirectory.class).size());
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertEquals("1.467 seconds", directory.getDescription(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TIME));
        assertArrayEquals(TRANSFORM, (double[]) directory.getObject(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TRANSFORM), 0d);
        assertNoErrors(metadata);
    }

    @Test
    public void testTheDefaultReadersLeaveTheSampleOfAStillImageUnread() throws Exception
    {
        byte[] file = mediaDataFirst(transformEntry(), 1, stillImageSample(72));

        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(file));
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertNotNull(directory);
        assertEquals(1, directory.getTagCount());
        assertNoErrors(metadata);
    }

    @Test
    public void testAStillImageSampleWithoutATransformGivesTheTimeAlone() throws Exception
    {
        byte[] file = mediaDataFirst(stillImageEntry(), 1, concat(int32(9), int32(1), new byte[] {(byte) 0xFF}));

        Metadata metadata = readWithTransform(IsoInput.of(new ByteArrayInputStream(file)));
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertNotNull(directory);
        assertEquals("1.467 seconds", directory.getDescription(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TIME));
        assertEquals(1, directory.getTagCount());
        assertNoErrors(metadata);
    }

    @Test
    public void testATransformOfAnotherSizeIsLeftOut() throws Exception
    {
        byte[] file = mediaDataFirst(transformEntry(), 1, stillImageSample(64));

        Metadata metadata = readWithTransform(IsoInput.of(new ByteArrayInputStream(file)));
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertNotNull(directory);
        assertFalse(directory.containsTag(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TRANSFORM));
        assertEquals("1920 x 1440", directory.getDescription(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_REFERENCE_DIMENSIONS));
        assertNoErrors(metadata);
    }

    @Test
    public void testAStillImageTrackWithSeveralSamplesGivesNoTransform() throws Exception
    {
        byte[] sample = stillImageSample(72);
        byte[] file = mediaDataFirst(transformEntry(), 2, concat(sample, sample));

        Metadata metadata = readWithTransform(IsoInput.of(new ByteArrayInputStream(file)));
        assertNull(metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class));
        assertNoErrors(metadata);
    }

    @Test
    public void testTheTransformReaderAloneMakesNoDirectory() throws Exception
    {
        byte[] file = mediaDataFirst(transformEntry(), 1, stillImageSample(72));

        Metadata metadata = Mp4MetadataReader.readMetadata(IsoInput.of(new ByteArrayInputStream(file)),
            Collections.singletonList(Mp4MetadataReader.LIVE_PHOTO_TRANSFORM_READER));
        assertNull(metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class));
        assertNoErrors(metadata);
    }

    @Test
    public void testTheQuickTimeReaderTakesTheTransformReader() throws Exception
    {
        byte[] file = mediaDataFirst(transformEntry(), 1, stillImageSample(72));
        List<IsoBoxReader> readers = new ArrayList<IsoBoxReader>(QuickTimeMetadataReader.ALL_READERS);
        readers.add(Mp4MetadataReader.LIVE_PHOTO_TRANSFORM_READER);

        Metadata metadata = QuickTimeMetadataReader.readMetadata(IsoInput.of(new ByteArrayInputStream(file)), readers);
        QuickTimeLivePhotoDirectory directory = metadata.getFirstDirectoryOfType(QuickTimeLivePhotoDirectory.class);
        assertNotNull(directory);
        assertArrayEquals(TRANSFORM, (double[]) directory.getObject(QuickTimeLivePhotoDirectory.TAG_STILL_IMAGE_TRANSFORM), 0d);
        assertSame(metadata.getFirstDirectoryOfType(QuickTimeDirectory.class), directory.getParent());
        assertNoErrors(metadata);
    }

    private static final double[] TRANSFORM = {1, 0, 4.5, 0, 1, -4.75, 0, 0, 1};

    private static Metadata readWithTransform(IsoInput input) throws Exception
    {
        List<IsoBoxReader> readers = new ArrayList<IsoBoxReader>(Mp4MetadataReader.ALL_READERS);
        readers.add(Mp4MetadataReader.LIVE_PHOTO_TRANSFORM_READER);
        return Mp4MetadataReader.readMetadata(input, readers);
    }

    private static byte[] transformEntry()
    {
        return box("mebx", new byte[8], localKeys(STILL_IMAGE_TIME,
            "com.apple.quicktime.live-photo-still-image-transform",
            "com.apple.quicktime.live-photo-still-image-transform-reference-dimensions"));
    }

    /** A sample of {@link #transformEntry()}: the marker, {@code transformSize} bytes of {@link #TRANSFORM} and the dimensions 1920 and 1440. */
    private static byte[] stillImageSample(int transformSize)
    {
        ByteBuffer transform = ByteBuffer.allocate(72);
        for (double value : TRANSFORM)
            transform.putDouble(value);
        return concat(
            concat(int32(9), int32(1), new byte[] {(byte) 0xFF}),
            concat(int32(8 + transformSize), int32(2), Arrays.copyOf(transform.array(), transformSize)),
            concat(int32(16), int32(3), ByteBuffer.allocate(8).putFloat(1920f).putFloat(1440f).array()));
    }

    /** A movie as Apple writes it: {@code mdat}, holding the samples of the still image track, before {@code moov}. */
    private static byte[] mediaDataFirst(byte[] entry, int samples, byte[] mediaData)
    {
        byte[] ftyp = ftyp("qt  ");
        return concat(ftyp, box("mdat", mediaData), stillImageMovie(entry, samples, mediaData.length / samples, ftyp.length + 8));
    }

    /** A movie whose still image track has {@code samples} samples of {@code sampleSize} bytes in one chunk at {@code offset}. */
    private static byte[] stillImageMovie(byte[] entry, int samples, int sampleSize, long offset)
    {
        byte[] stbl = box("stbl",
            box("stsd", int32(0), int32(1), entry),
            box("stts", int32(0), int32(1), int32(samples), int32(1)),
            box("stsc", int32(0), int32(1), int32(1), int32(samples), int32(1)),
            box("stsz", int32(0), int32(sampleSize), int32(samples)),
            box("stco", int32(0), int32(1), int32(offset)));
        return box("moov", movieHeader(600),
            box("trak", box("tkhd", int32(0), int32(0), int32(0), int32(3), new byte[72]), box("edts", editList(880, -1, samples, 0)),
                box("mdia", mediaHeader(EPOCH_1904, EPOCH_1904, 600, samples), handler("meta"), box("minf", stbl))));
    }

    private static final String STILL_IMAGE_TIME = "com.apple.quicktime.still-image-time";

    /** The 'keys' of a 'mebx' sample entry: a box per key, named by its local ID from 1, holding a 'keyd'. */
    private static byte[] localKeys(String... keys)
    {
        byte[][] boxes = new byte[keys.length][];
        for (int i = 0; i < keys.length; i++)
            boxes[i] = box(int32(i + 1), box("keyd", ascii("mdta"), ascii(keys[i])));
        return box("keys", boxes);
    }

    /** An 'mvhd' of version 0 with {@code timeScale} ticks a second. */
    private static byte[] movieHeader(long timeScale)
    {
        return box("mvhd", int32(0), int32(0), int32(0), int32(timeScale), int32(881), new byte[80]);
    }

    /** An 'elst' of version 0 with a segment per pair of duration and media time. */
    private static byte[] editList(long... edits)
    {
        byte[][] entries = new byte[edits.length / 2][];
        for (int i = 0; i < entries.length; i++)
            entries[i] = concat(int32(edits[i * 2]), int32(edits[i * 2 + 1]), int32(0x10000));
        return box("elst", int32(0), int32(entries.length), concat(entries));
    }

    /** A timed metadata track with the edit list {@code elst}, {@code samples} samples and the sample entries {@code entries}. */
    private static byte[] metadataTrack(byte[] elst, int samples, byte[]... entries)
    {
        byte[] stbl = box("stbl",
            box("stsd", int32(0), int32(entries.length), concat(entries)),
            box("stts", int32(0), int32(1), int32(samples), int32(1)));
        return box("trak", box("tkhd", int32(0), int32(0), int32(0), int32(3), new byte[72]), box("edts", elst),
            box("mdia", mediaHeader(EPOCH_1904, EPOCH_1904, 600, 1), handler("meta"), box("minf", stbl)));
    }

    private static byte[] stillImageEntry()
    {
        return box("mebx", new byte[8], localKeys(STILL_IMAGE_TIME));
    }

    private static void assertNoErrors(Metadata metadata)
    {
        for (Directory directory : metadata.getDirectories())
            assertFalse(directory.getName() + ": " + directory.getErrors(), directory.hasErrors());
    }

    private static byte[] ftyp(String brand)
    {
        return box("ftyp", ascii(brand), int32(0), ascii(brand));
    }

    /**
     * A media handler 'hdlr' whose component subtype is {@code subtype}: the subtype names the
     * media or metadata kind, {@code vide}, {@code soun}, {@code mdta}, and so on; then three
     * reserved words and an empty name.
     */
    private static byte[] handler(String subtype)
    {
        return box("hdlr", int32(0), ascii("mhlr"), ascii(subtype), new byte[12], new byte[] {0});
    }

    /** An 'mdhd' of version 0. */
    private static byte[] mediaHeader(long creation, long modification, long timeScale, long duration)
    {
        return box("mdhd", int32(0), int32(creation), int32(modification), int32(timeScale), int32(duration), int16(0), int16(0));
    }

    /** A 'keys' entry: its size, the 'mdta' namespace and the key. */
    private static byte[] key(String key)
    {
        byte[] name = ascii(key);
        return concat(int32(8 + name.length), ascii("mdta"), name);
    }

    private static byte[] box(String type, byte[]... payload)
    {
        return box(ascii(type), payload);
    }

    private static byte[] box(byte[] type, byte[]... payload)
    {
        byte[] body = concat(payload);
        return concat(int32(8 + body.length), type, body);
    }

    private static byte[] int32(long value)
    {
        return new byte[] {(byte) (value >> 24), (byte) (value >> 16), (byte) (value >> 8), (byte) value};
    }

    private static byte[] int16(int value)
    {
        return new byte[] {(byte) (value >> 8), (byte) value};
    }

    private static byte[] ascii(String value)
    {
        return value.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] concat(byte[]... parts)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts)
            out.write(part, 0, part.length);
        return out.toByteArray();
    }
}
