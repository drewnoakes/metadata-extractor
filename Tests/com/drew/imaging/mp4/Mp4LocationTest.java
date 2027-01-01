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

import com.drew.metadata.Metadata;
import com.drew.metadata.mov.metadata.QuickTimeMetadataDirectory;
import com.drew.metadata.mp4.Mp4Directory;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class Mp4LocationTest
{
    @Test
    public void testDegrees() throws Exception
    {
        Mp4Directory directory = location("+48.8577-002.2950/");
        assertEquals(48.8577, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e-9);
        assertEquals(-2.2950, directory.getDouble(Mp4Directory.TAG_LONGITUDE), 1e-9);
        assertFalse(directory.containsTag(Mp4Directory.TAG_ALTITUDE));
    }

    @Test
    public void testDegreesWithoutFraction() throws Exception
    {
        Mp4Directory directory = location("-48+002/");
        assertEquals(-48, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e-9);
        assertEquals(2, directory.getDouble(Mp4Directory.TAG_LONGITUDE), 1e-9);
    }

    @Test
    public void testDegreesAndMinutes() throws Exception
    {
        Mp4Directory directory = location("+4851.462-00217.700/");
        assertEquals(48.8577, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e-9);
        assertEquals(-2.295, directory.getDouble(Mp4Directory.TAG_LONGITUDE), 1e-9);
    }

    @Test
    public void testDegreesMinutesAndSeconds() throws Exception
    {
        Mp4Directory directory = location("-485127.72+0021742.0/");
        assertEquals(-48.8577, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e-9);
        assertEquals(2.295, directory.getDouble(Mp4Directory.TAG_LONGITUDE), 1e-9);
    }

    @Test
    public void testAltitude() throws Exception
    {
        Mp4Directory directory = location("+48.8577+002.2950+035.5CRSWGS_84/");
        assertEquals(48.8577, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e-9);
        assertEquals(2.2950, directory.getDouble(Mp4Directory.TAG_LONGITUDE), 1e-9);
        assertEquals(35.5, directory.getDouble(Mp4Directory.TAG_ALTITUDE), 1e-9);
        assertEquals(-12, location("+48.8577+002.2950-012/").getDouble(Mp4Directory.TAG_ALTITUDE), 1e-9);
    }

    @Test
    public void testCommaAsDecimalMarker() throws Exception
    {
        Mp4Directory directory = location("+48,8577-002,2950+035,5/");
        assertEquals(48.8577, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e-9);
        assertEquals(-2.2950, directory.getDouble(Mp4Directory.TAG_LONGITUDE), 1e-9);
        assertEquals(35.5, directory.getDouble(Mp4Directory.TAG_ALTITUDE), 1e-9);
        directory = location("+48-002,2950/");
        assertEquals(48, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e-9);
        assertEquals(-2.2950, directory.getDouble(Mp4Directory.TAG_LONGITUDE), 1e-9);
        assertFalse(directory.containsTag(Mp4Directory.TAG_ALTITUDE));
    }

    @Test
    public void testTheFirstLocationIsKeptWhole() throws Exception
    {
        byte[] file = box("moov",
            box("udta", xyz("Paris"), xyz("+48.8577+002.2950+035.5/")),
            box("trak", box("udta", xyz("+40.6894-074.0447/"))));
        Mp4Directory directory = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(file)).getFirstDirectoryOfType(Mp4Directory.class);
        assertEquals(48.8577, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e-9);
        assertEquals(2.2950, directory.getDouble(Mp4Directory.TAG_LONGITUDE), 1e-9);
        assertEquals(35.5, directory.getDouble(Mp4Directory.TAG_ALTITUDE), 1e-9);

        file = box("moov",
            box("udta", xyz("+40.6894-074.0447/")),
            box("trak", box("udta", xyz("+48.8577+002.2950+035.5/"))));
        directory = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(file)).getFirstDirectoryOfType(Mp4Directory.class);
        assertEquals(40.6894, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e-9);
        assertEquals(-74.0447, directory.getDouble(Mp4Directory.TAG_LONGITUDE), 1e-9);
        assertFalse(directory.containsTag(Mp4Directory.TAG_ALTITUDE));
    }

    @Test
    public void testTheLocationOfApplesKeyIsRead() throws Exception
    {
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(box("moov", locationKey("+4851.462-00217.700+035.5/"))));
        Mp4Directory directory = metadata.getFirstDirectoryOfType(Mp4Directory.class);
        assertEquals(48.8577, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e-9);
        assertEquals(-2.2950, directory.getDouble(Mp4Directory.TAG_LONGITUDE), 1e-9);
        assertEquals(35.5, directory.getDouble(Mp4Directory.TAG_ALTITUDE), 1e-9);
        assertEquals("+4851.462-00217.700+035.5/",
            metadata.getFirstDirectoryOfType(QuickTimeMetadataDirectory.class).getString(QuickTimeMetadataDirectory.TAG_LOCATION_ISO6709));
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testTheFirstOfUserDataAndApplesKeyIsTheLocation() throws Exception
    {
        byte[] file = box("moov", box("udta", xyz("+40.6894-074.0447/")), locationKey("+48.8577+002.2950+035.5/"));
        Mp4Directory directory = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(file)).getFirstDirectoryOfType(Mp4Directory.class);
        assertEquals(40.6894, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e-9);
        assertFalse(directory.containsTag(Mp4Directory.TAG_ALTITUDE));

        file = box("moov", locationKey("+48.8577+002.2950+035.5/"), box("udta", xyz("+40.6894-074.0447/")));
        directory = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(file)).getFirstDirectoryOfType(Mp4Directory.class);
        assertEquals(48.8577, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e-9);
        assertEquals(35.5, directory.getDouble(Mp4Directory.TAG_ALTITUDE), 1e-9);
    }

    /** A 'meta' of keys and values whose one key is Apple's location, with {@code text} as its value. */
    private static byte[] locationKey(String text)
    {
        byte[] key = "com.apple.quicktime.location.ISO6709".getBytes(StandardCharsets.ISO_8859_1);
        byte[] value = text.getBytes(StandardCharsets.ISO_8859_1);
        return box("meta",
            box("hdlr", new byte[8], "mdta".getBytes(StandardCharsets.ISO_8859_1), new byte[13]),
            box("keys", new byte[] {0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, (byte) (8 + key.length)}, "mdta".getBytes(StandardCharsets.ISO_8859_1), key),
            box("ilst", box("\0\0\0\1", box("data", new byte[] {0, 0, 0, 1, 0, 0, 0, 0}, value))));
    }

    @Test
    public void testTextWithoutCoordinatesSetsNothing() throws Exception
    {
        for (String text : new String[] {"", "Paris", "+48.8577", "48.8577 2.2950"}) {
            Mp4Directory directory = location(text);
            assertFalse(text, directory.containsTag(Mp4Directory.TAG_LATITUDE));
            assertFalse(text, directory.containsTag(Mp4Directory.TAG_LONGITUDE));
            assertFalse(text, directory.hasErrors());
        }
    }

    @Test
    public void testDigitsBeyondAnyFormAreReadAsDegrees() throws Exception
    {
        Mp4Directory directory = location("+123456789012345678901234567890.5+1/");
        assertEquals(1.2345678901234568e29, directory.getDouble(Mp4Directory.TAG_LATITUDE), 1e15);
        assertEquals(1, directory.getDouble(Mp4Directory.TAG_LONGITUDE), 1e-9);
        assertFalse(directory.hasErrors());
    }

    /** The MP4 directory of a file whose {@code udta} holds {@code text} in a {@code ©xyz} box. */
    private static Mp4Directory location(String text) throws Exception
    {
        Metadata metadata = Mp4MetadataReader.readMetadata(new ByteArrayInputStream(box("moov", box("udta", xyz(text)))));
        return metadata.getFirstDirectoryOfType(Mp4Directory.class);
    }

    private static byte[] xyz(String text)
    {
        byte[] value = text.getBytes(StandardCharsets.UTF_8);
        return box("\u00A9xyz", new byte[] {(byte) (value.length >> 8), (byte) value.length, 0x15, (byte) 0xC7}, value);
    }

    private static byte[] box(String type, byte[]... payload)
    {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        for (byte[] part : payload)
            content.write(part, 0, part.length);
        int size = 8 + content.size();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] {(byte) (size >> 24), (byte) (size >> 16), (byte) (size >> 8), (byte) size}, 0, 4);
        out.write(type.getBytes(StandardCharsets.ISO_8859_1), 0, 4);
        out.write(content.toByteArray(), 0, content.size());
        return out.toByteArray();
    }
}
