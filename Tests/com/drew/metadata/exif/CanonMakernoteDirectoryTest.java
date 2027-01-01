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
package com.drew.metadata.exif;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.makernotes.CanonMakernoteDirectory;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;

public class CanonMakernoteDirectoryTest
{
    private static final int TYPE_INT32S = 9;
    private static final int TAG_AF_INFO_ARRAY = 0x0012;

    @Test
    public void testAfInfo() throws Exception
    {
        // One AF point: eight leading values, x and y positions, points in focus, primary point
        CanonMakernoteDirectory directory = readAfInfo(1, 1, 3072, 2048, 3000, 2000, 50, 60, 7, 8, 1, 0);

        assertFalse(directory.hasErrors());
        assertEquals(1, directory.getInt(CanonMakernoteDirectory.AFInfo.TAG_NUM_AF_POINTS));
        assertEquals(60, directory.getInt(CanonMakernoteDirectory.AFInfo.TAG_AF_AREA_HEIGHT));
        assertArrayEquals(new int[] { 7 }, directory.getIntArray(CanonMakernoteDirectory.AFInfo.TAG_AF_AREA_X_POSITIONS));
        assertArrayEquals(new int[] { 8 }, directory.getIntArray(CanonMakernoteDirectory.AFInfo.TAG_AF_AREA_Y_POSITIONS));
        assertArrayEquals(new int[] { 1 }, directory.getIntArray(CanonMakernoteDirectory.AFInfo.TAG_AF_POINTS_IN_FOCUS));
    }

    @Test
    public void testAfInfoWithoutValues() throws Exception
    {
        CanonMakernoteDirectory directory = readAfInfo();

        assertEquals(1, directory.getErrorCount());
        assertEquals("Canon AF Info array is empty.", directory.getErrors().iterator().next());
        assertFalse(directory.containsTag(CanonMakernoteDirectory.AFInfo.TAG_NUM_AF_POINTS));
    }

    @Test
    public void testAfInfoWithInvalidPointCount() throws Exception
    {
        // The count is stored as is in the file, and an array is created for that number of points
        for (int count : new int[] { -1, Integer.MIN_VALUE, 13, Integer.MAX_VALUE }) {
            CanonMakernoteDirectory directory = readAfInfo(count, 1, 3072, 2048, 3000, 2000, 50, 60, 7, 8, 1, 0);

            assertEquals(1, directory.getErrorCount());
            assertEquals("Invalid number of AF points: " + count, directory.getErrors().iterator().next());
            assertEquals(count, directory.getInt(CanonMakernoteDirectory.AFInfo.TAG_NUM_AF_POINTS));
            assertEquals(60, directory.getInt(CanonMakernoteDirectory.AFInfo.TAG_AF_AREA_HEIGHT));
            assertFalse(directory.containsTag(CanonMakernoteDirectory.AFInfo.TAG_AF_AREA_X_POSITIONS));
        }
    }

    /** Reads a JPEG whose Canon makernote holds just the AF info tag, with the given values. */
    private static CanonMakernoteDirectory readAfInfo(int... values) throws Exception
    {
        final int makeOffset = 8 + 2 + 2 * 12 + 4;
        final int subIfdOffset = makeOffset + 6;
        final int makernoteOffset = subIfdOffset + 2 + 12 + 4;
        final int valuesOffset = makernoteOffset + 2 + 12 + 4;
        final int tiffLength = valuesOffset + 4 * values.length;

        ByteBuffer jpeg = ByteBuffer.allocate(12 + tiffLength + 4);
        jpeg.putShort((short)0xFFD8);
        jpeg.putShort((short)0xFFE1).putShort((short)(8 + tiffLength)).put("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        jpeg.putShort((short)0x4D4D).putShort((short)42).putInt(8);

        jpeg.putShort((short)2);
        putEntry(jpeg, ExifDirectoryBase.TAG_MAKE, 2, 6, makeOffset);
        putEntry(jpeg, ExifIFD0Directory.TAG_EXIF_SUB_IFD_OFFSET, 4, 1, subIfdOffset);
        jpeg.putInt(0);
        jpeg.put("Canon\0".getBytes(StandardCharsets.US_ASCII));

        jpeg.putShort((short)1);
        putEntry(jpeg, ExifDirectoryBase.TAG_MAKERNOTE, 7, tiffLength - makernoteOffset, makernoteOffset);
        jpeg.putInt(0);

        jpeg.putShort((short)1);
        putEntry(jpeg, TAG_AF_INFO_ARRAY, TYPE_INT32S, values.length, valuesOffset);
        jpeg.putInt(0);
        for (int value : values)
            jpeg.putInt(value);
        jpeg.putShort((short)0xFFDA).putShort((short)2);

        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpeg.array()));
        CanonMakernoteDirectory directory = metadata.getFirstDirectoryOfType(CanonMakernoteDirectory.class);
        assertNotNull(directory);
        return directory;
    }

    private static void putEntry(ByteBuffer buffer, int tagType, int format, int count, int value)
    {
        buffer.putShort((short)tagType).putShort((short)format).putInt(count).putInt(value);
    }
}
