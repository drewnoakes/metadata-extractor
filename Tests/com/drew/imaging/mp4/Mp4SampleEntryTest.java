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

import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.mp4.media.Mp4MediaDirectory;
import com.drew.metadata.mp4.media.Mp4SoundDirectory;
import com.drew.metadata.mp4.media.Mp4TextDirectory;
import com.drew.metadata.mp4.media.Mp4VideoDirectory;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class Mp4SampleEntryTest
{
    /**
     * An ES_Descriptor (3) of 25 bytes: ES_ID and flags, a DecoderConfigDescriptor (4) of 17 with
     * the buffer size, the maximum and average bitrate and a DecoderSpecificInfo (5), then an
     * SLConfigDescriptor (6).
     */
    private static final byte[] ESDS = esds(25, 17);

    private static byte[] esds(int esLength, int configLength)
    {
        return esds(esLength, configLength, 2, 1);
    }

    private static byte[] esds(int esLength, int configLength, int specificLength, int slLength)
    {
        return box("esds", int32(0),
            new byte[] {0x03, (byte) esLength}, int16(1), new byte[] {0},
            new byte[] {0x04, (byte) configLength, 0x40, 0x15}, new byte[] {0, 0x18, 0}, int32(192000), int32(128000),
            new byte[] {0x05, (byte) specificLength, 0x12, 0x10},
            new byte[] {0x06, (byte) slLength, 2});
    }

    @Test
    public void testBitratesOfSoundAndVideo() throws Exception
    {
        byte[] video = box("avc1", new byte[78], box("btrt", int32(0), int32(5000000), int32(3500000)));
        Metadata metadata = read(box("moov", trak("soun", soundEntry("mp4a", 0, ESDS)), trak("vide", video)));

        Mp4SoundDirectory sound = metadata.getFirstDirectoryOfType(Mp4SoundDirectory.class);
        assertEquals(192000, sound.getLong(Mp4SoundDirectory.TAG_MAX_BITRATE));
        assertEquals(128000, sound.getLong(Mp4SoundDirectory.TAG_AVERAGE_BITRATE));
        assertFalse(sound.containsTag(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));

        Mp4VideoDirectory videoDirectory = metadata.getFirstDirectoryOfType(Mp4VideoDirectory.class);
        assertEquals(5000000, videoDirectory.getLong(Mp4VideoDirectory.TAG_MAX_BITRATE));
        assertEquals(3500000, videoDirectory.getLong(Mp4VideoDirectory.TAG_AVERAGE_BITRATE));
        assertFalse(videoDirectory.containsTag(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testBitratesOfASoundDescriptionWithWave() throws Exception
    {
        // QuickTime's sound description of version 1 has 16 more bytes and nests 'esds' in 'wave'
        byte[] entry = soundEntry("mp4a", 1, new byte[16], box("wave", box("frma", ascii("mp4a")), ESDS));
        Metadata metadata = read(box("moov", trak("soun", entry)));
        Mp4SoundDirectory sound = metadata.getFirstDirectoryOfType(Mp4SoundDirectory.class);
        assertEquals(192000, sound.getLong(Mp4SoundDirectory.TAG_MAX_BITRATE));
        assertEquals(128000, sound.getLong(Mp4SoundDirectory.TAG_AVERAGE_BITRATE));
        assertFalse(sound.containsTag(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testUnknownBitratesAreLeftOut() throws Exception
    {
        byte[] video = box("avc1", new byte[78], box("btrt", int32(0), int32(0), int32(3500000)));
        Mp4VideoDirectory directory = read(box("moov", trak("vide", video))).getFirstDirectoryOfType(Mp4VideoDirectory.class);
        assertFalse(directory.containsTag(Mp4VideoDirectory.TAG_MAX_BITRATE));
        assertEquals(3500000, directory.getLong(Mp4VideoDirectory.TAG_AVERAGE_BITRATE));
    }

    @Test
    public void testProtectedEntryGivesTheOriginalFormatAndTheScheme() throws Exception
    {
        byte[] sinf = box("sinf", box("frma", ascii("avc1")), box("schm", int32(0), ascii("cenc"), int32(0x10000)));
        Metadata metadata = read(box("moov", trak("vide", box("encv", new byte[78], sinf))));
        Mp4VideoDirectory directory = metadata.getFirstDirectoryOfType(Mp4VideoDirectory.class);
        assertEquals("avc1", directory.getString(Mp4VideoDirectory.TAG_COMPRESSION_TYPE_RAW));
        assertEquals("cenc", directory.getString(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testACodeThatIsNotPrintableIsDescribedInHex() throws Exception
    {
        byte[] sinf = box("sinf", box("frma", ascii("\u00A9abc")), box("schm", int32(0), int32(1), int32(0x10000)));
        Metadata metadata = read(box("moov",
            trak("vide", box("\0\0\0\0", new byte[78])),
            trak("soun", soundEntry("\u00A9abc", 0)),
            trak("soun", soundEntry("enca", 0, sinf))));

        Mp4VideoDirectory video = metadata.getFirstDirectoryOfType(Mp4VideoDirectory.class);
        assertEquals("\0\0\0\0", video.getString(Mp4VideoDirectory.TAG_COMPRESSION_TYPE_RAW));
        assertEquals("0x00000000", video.getDescription(Mp4VideoDirectory.TAG_COMPRESSION_TYPE_RAW));

        List<Mp4SoundDirectory> sound = new ArrayList<Mp4SoundDirectory>(metadata.getDirectoriesOfType(Mp4SoundDirectory.class));
        assertEquals("\u00A9abc", sound.get(0).getString(Mp4SoundDirectory.TAG_AUDIO_FORMAT_RAW));
        assertEquals("0xA9616263", sound.get(0).getDescription(Mp4SoundDirectory.TAG_AUDIO_FORMAT_RAW));
        assertEquals("0xA9616263", sound.get(1).getDescription(Mp4SoundDirectory.TAG_AUDIO_FORMAT_RAW));
        assertEquals("0x00000001", sound.get(1).getDescription(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testAPrintableCodeIsDescribedAsItIs() throws Exception
    {
        byte[] sinf = box("sinf", box("frma", ascii("avc1")), box("schm", int32(0), ascii("cenc"), int32(0x10000)));
        Metadata metadata = read(box("moov", trak("vide", box("encv", new byte[78], sinf)), trak("soun", soundEntry("mp4a", 0)), trak("soun", soundEntry("ac-3", 0))));

        Mp4VideoDirectory video = metadata.getFirstDirectoryOfType(Mp4VideoDirectory.class);
        assertEquals("avc1", video.getDescription(Mp4VideoDirectory.TAG_COMPRESSION_TYPE_RAW));
        assertEquals("cenc", video.getDescription(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));
        List<Mp4SoundDirectory> sound = new ArrayList<Mp4SoundDirectory>(metadata.getDirectoriesOfType(Mp4SoundDirectory.class));
        assertEquals("mp4a", sound.get(0).getDescription(Mp4SoundDirectory.TAG_AUDIO_FORMAT_RAW));
        assertEquals("ac-3", sound.get(1).getDescription(Mp4SoundDirectory.TAG_AUDIO_FORMAT_RAW));
        assertFalse(sound.get(0).containsTag(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));
    }

    @Test
    public void testProtectedEntryWithoutSchemeInformationIsItsOwnScheme() throws Exception
    {
        Metadata metadata = read(box("moov", trak("soun", soundEntry("drms", 0))));
        Mp4SoundDirectory directory = metadata.getFirstDirectoryOfType(Mp4SoundDirectory.class);
        assertEquals("drms", directory.getString(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));
        assertEquals("drms", directory.getString(Mp4SoundDirectory.TAG_AUDIO_FORMAT_RAW));
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testOriginalFormatOfAnUnprotectedEntryIsIgnored() throws Exception
    {
        byte[] sinf = box("sinf", box("frma", ascii("hvc1")));
        Mp4VideoDirectory directory = read(box("moov", trak("vide", box("avc1", new byte[78], sinf)))).getFirstDirectoryOfType(Mp4VideoDirectory.class);
        assertEquals("avc1", directory.getString(Mp4VideoDirectory.TAG_COMPRESSION_TYPE_RAW));
        assertFalse(directory.containsTag(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));
    }

    @Test
    public void testOnlyTheFirstSampleEntryIsRead() throws Exception
    {
        byte[] first = box("avc1", new byte[78]);
        byte[] second = box("encv", new byte[78], box("btrt", int32(0), int32(5000000), int32(3500000)),
            box("sinf", box("frma", ascii("hvc1")), box("schm", int32(0), ascii("cenc"), int32(0x10000))));
        Metadata metadata = read(box("moov", trak("vide", first, second)));
        Mp4VideoDirectory directory = metadata.getFirstDirectoryOfType(Mp4VideoDirectory.class);
        assertEquals("avc1", directory.getString(Mp4VideoDirectory.TAG_COMPRESSION_TYPE_RAW));
        assertFalse(directory.containsTag(Mp4VideoDirectory.TAG_MAX_BITRATE));
        assertFalse(directory.containsTag(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testDecoderConfigurationThatEndsEarlyIsReported() throws Exception
    {
        // the ES_Descriptor announces a URL of 200 bytes that the box does not hold
        byte[] esds = box("esds", int32(0), new byte[] {0x03, 23}, int16(1), new byte[] {0x40, (byte) 200}, new byte[20]);
        Metadata metadata = read(box("moov", trak("soun", soundEntry("mp4a", 0, esds))));
        Mp4SoundDirectory directory = metadata.getFirstDirectoryOfType(Mp4SoundDirectory.class);
        assertFalse(directory.containsTag(Mp4SoundDirectory.TAG_MAX_BITRATE));
        assertEquals("mp4a", directory.getString(Mp4SoundDirectory.TAG_AUDIO_FORMAT_RAW));
        assertTrue(metadata.hasErrors());
    }

    @Test
    public void testDescriptorLengthsThatDoNotFitAreReported() throws Exception
    {
        // the ES_Descriptor is longer than the box, the DecoderConfigDescriptor longer than the
        // ES_Descriptor, or shorter than its own fields
        for (int[] lengths : new int[][] {{26, 17}, {25, 127}, {25, 21}, {25, 12}}) {
            String name = lengths[0] + ", " + lengths[1];
            Metadata metadata = read(box("moov", trak("soun", soundEntry("mp4a", 0, esds(lengths[0], lengths[1])))));
            Mp4SoundDirectory directory = metadata.getFirstDirectoryOfType(Mp4SoundDirectory.class);
            assertFalse(name, directory.containsTag(Mp4SoundDirectory.TAG_MAX_BITRATE));
            assertFalse(name, directory.containsTag(Mp4SoundDirectory.TAG_AVERAGE_BITRATE));
            assertEquals(name, "mp4a", directory.getString(Mp4SoundDirectory.TAG_AUDIO_FORMAT_RAW));
            assertTrue(name, metadata.hasErrors());
        }
    }

    @Test
    public void testDescriptorsAfterTheBitratesAreChecked() throws Exception
    {
        // the DecoderSpecificInfo is longer than the DecoderConfigDescriptor, or the
        // SLConfigDescriptor longer than the ES_Descriptor
        for (int[] lengths : new int[][] {{127, 1}, {3, 1}, {2, 2}, {2, 127}}) {
            String name = lengths[0] + ", " + lengths[1];
            Metadata metadata = read(box("moov", trak("soun", soundEntry("mp4a", 0, esds(25, 17, lengths[0], lengths[1])))));
            Mp4SoundDirectory directory = metadata.getFirstDirectoryOfType(Mp4SoundDirectory.class);
            assertFalse(name, directory.containsTag(Mp4SoundDirectory.TAG_MAX_BITRATE));
            assertFalse(name, directory.containsTag(Mp4SoundDirectory.TAG_AVERAGE_BITRATE));
            assertEquals(name, 1, errors(metadata).size());
            assertTrue(errors(metadata).get(0), errors(metadata).get(0).contains("does not fit"));
        }
    }

    @Test
    public void testDecoderConfigurationShorterThanItsFieldsIsReported() throws Exception
    {
        byte[][] payloads = {
            {0, 0, 0, 0, 0x03, 0x7f, 0, 1, 0},
            {0, 0, 0, 0, 0x03},
            {0, 0},
            {}
        };
        for (byte[] payload : payloads) {
            String name = payload.length + " bytes";
            Metadata metadata = read(box("moov", trak("soun", soundEntry("mp4a", 0, box("esds", payload)))));
            Mp4SoundDirectory directory = metadata.getFirstDirectoryOfType(Mp4SoundDirectory.class);
            assertFalse(name, directory.containsTag(Mp4SoundDirectory.TAG_MAX_BITRATE));
            assertEquals(name, "mp4a", directory.getString(Mp4SoundDirectory.TAG_AUDIO_FORMAT_RAW));
            assertEquals(name, 1, errors(metadata).size());
        }
    }

    @Test
    public void testDescriptorLengthThatDoesNotEndIsReported() throws Exception
    {
        byte[] esds = box("esds", int32(0),
            new byte[] {0x03, 21}, int16(1), new byte[] {0},
            new byte[] {0x04, (byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x8d, 0x40, 0x15}, new byte[] {0, 0x18, 0}, int32(192000), int32(128000));
        Metadata metadata = read(box("moov", trak("soun", soundEntry("mp4a", 0, esds))));
        Mp4SoundDirectory directory = metadata.getFirstDirectoryOfType(Mp4SoundDirectory.class);
        assertFalse(directory.containsTag(Mp4SoundDirectory.TAG_MAX_BITRATE));
        assertFalse(directory.containsTag(Mp4SoundDirectory.TAG_AVERAGE_BITRATE));
        assertEquals(1, errors(metadata).size());
        assertTrue(errors(metadata).get(0), errors(metadata).get(0).contains("four bytes"));
    }

    @Test
    public void testDescriptorLengthOfSeveralBytes() throws Exception
    {
        byte[] esds = box("esds", int32(0),
            new byte[] {0x03, (byte) 0x80, (byte) 0x80, (byte) 0x80, 21}, int16(1), new byte[] {0},
            new byte[] {0x04, (byte) 0x80, (byte) 0x80, (byte) 0x80, 13, 0x40, 0x15}, new byte[] {0, 0x18, 0}, int32(192000), int32(128000));
        Metadata metadata = read(box("moov", trak("soun", soundEntry("mp4a", 0, esds))));
        Mp4SoundDirectory directory = metadata.getFirstDirectoryOfType(Mp4SoundDirectory.class);
        assertEquals(192000, directory.getLong(Mp4SoundDirectory.TAG_MAX_BITRATE));
        assertEquals(128000, directory.getLong(Mp4SoundDirectory.TAG_AVERAGE_BITRATE));
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testProtectedTextEntryIsItsOwnScheme() throws Exception
    {
        byte[] sinf = box("sinf", box("frma", ascii("wvtt")), box("schm", int32(0), ascii("cenc"), int32(0x10000)));
        Metadata metadata = read(box("moov", trak("text", box("enct", new byte[8], sinf)), trak("text", box("wvtt", new byte[8])), trak("text")));
        List<Mp4TextDirectory> directories = new ArrayList<Mp4TextDirectory>(metadata.getDirectoriesOfType(Mp4TextDirectory.class));
        assertEquals(3, directories.size());
        assertEquals("enct", directories.get(0).getString(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));
        assertFalse(directories.get(1).containsTag(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));
        assertFalse(directories.get(2).containsTag(Mp4MediaDirectory.TAG_PROTECTION_SCHEME));
        assertFalse(metadata.hasErrors());
    }

    private static List<String> errors(Metadata metadata)
    {
        List<String> errors = new ArrayList<String>();
        for (Directory directory : metadata.getDirectories()) {
            for (String error : directory.getErrors())
                errors.add(error);
        }
        return errors;
    }

    private static Metadata read(byte[] file)
    {
        return Mp4MetadataReader.readMetadata(new ByteArrayInputStream(file));
    }

    /** A sound sample entry of {@code version} with two channels of 16 bits, then {@code rest}. */
    private static byte[] soundEntry(String format, int version, byte[]... rest)
    {
        return box(format, new byte[8], int16(version), int16(0), int32(0), int16(2), int16(16), int16(0), int16(0), int32(44100 << 16), join(rest));
    }

    private static byte[] trak(String handler, byte[]... entries)
    {
        byte[] hdlr = box("hdlr", new byte[8], ascii(handler), new byte[13]);
        byte[] stsd = box("stsd", int32(0), int32(entries.length), join(entries));
        return box("trak", box("mdia", hdlr, box("minf", box("stbl", stsd))));
    }

    private static byte[] box(String type, byte[]... payload)
    {
        byte[] content = join(payload);
        return join(int32(8 + content.length), ascii(type), content);
    }

    private static byte[] int16(int value)
    {
        return new byte[] {(byte) (value >> 8), (byte) value};
    }

    private static byte[] int32(int value)
    {
        return new byte[] {(byte) (value >> 24), (byte) (value >> 16), (byte) (value >> 8), (byte) value};
    }

    private static byte[] ascii(String value)
    {
        return value.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] join(byte[]... parts)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts)
            out.write(part, 0, part.length);
        return out.toByteArray();
    }
}
