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
package com.drew.metadata.mp3;

import com.drew.metadata.Metadata;
import org.junit.Test;

import java.io.ByteArrayInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * Unit tests for {@link Mp3Reader}.
 */
public class Mp3ReaderTest
{
    private static final int MPEG1 = 3;
    private static final int MPEG2 = 2;

    private static final int LAYER1 = 3;
    private static final int LAYER2 = 2;
    private static final int LAYER3 = 1;

    @Test
    public void testBitrates_Mpeg1() throws Exception
    {
        assertBitrates(MPEG1, LAYER1, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448);
        assertBitrates(MPEG1, LAYER2, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384);
        assertBitrates(MPEG1, LAYER3, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320);
    }

    @Test
    public void testBitrates_Mpeg2() throws Exception
    {
        assertBitrates(MPEG2, LAYER1, 32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256);
        assertBitrates(MPEG2, LAYER2, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160);
        assertBitrates(MPEG2, LAYER3, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160);
    }

    @Test
    public void testFrameSize() throws Exception
    {
        // 128 kbps at 44100 Hz
        assertEquals("136 bytes", extract(MPEG1, LAYER1, 4).getString(Mp3Directory.TAG_FRAME_SIZE));
        assertEquals("417 bytes", extract(MPEG1, LAYER2, 8).getString(Mp3Directory.TAG_FRAME_SIZE));
        assertEquals("417 bytes", extract(MPEG1, LAYER3, 9).getString(Mp3Directory.TAG_FRAME_SIZE));

        // 64 kbps at 22050 Hz
        assertEquals("136 bytes", extract(MPEG2, LAYER1, 4).getString(Mp3Directory.TAG_FRAME_SIZE));
        assertEquals("417 bytes", extract(MPEG2, LAYER2, 8).getString(Mp3Directory.TAG_FRAME_SIZE));
        assertEquals("208 bytes", extract(MPEG2, LAYER3, 8).getString(Mp3Directory.TAG_FRAME_SIZE));
    }

    private static void assertBitrates(int id, int layer, int... expected) throws Exception
    {
        for (int i = 0; i < expected.length; i++)
            assertEquals("index " + (i + 1), expected[i], extract(id, layer, i + 1).getInt(Mp3Directory.TAG_BITRATE));
    }

    private static Mp3Directory extract(int id, int layer, int bitrateIndex)
    {
        // Sync word, version, layer, no CRC, then the bitrate index with frequency index 0
        byte[] header = { (byte)0xFF, (byte)(0xE1 | id << 3 | layer << 1), (byte)(bitrateIndex << 4), 0 };

        Metadata metadata = new Metadata();
        new Mp3Reader().extract(new ByteArrayInputStream(header), metadata);

        Mp3Directory directory = metadata.getFirstDirectoryOfType(Mp3Directory.class);
        assertFalse(directory.hasErrors());
        return directory;
    }
}
