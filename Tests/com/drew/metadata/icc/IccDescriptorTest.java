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

package com.drew.metadata.icc;

import com.drew.lang.ByteArrayReader;
import com.drew.metadata.Metadata;
import org.junit.Test;

import java.nio.ByteBuffer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/**
 * Unit tests for {@link IccDescriptor}.
 */
public class IccDescriptorTest
{
    @Test
    public void testFormatDoubleAsString_ZeroPrecision()
    {
        assertEquals("0", IccDescriptor.formatDoubleAsString(0.4, 0, false));
        assertEquals("1", IccDescriptor.formatDoubleAsString(0.5, 0, false));
        assertEquals("2", IccDescriptor.formatDoubleAsString(1.6, 0, false));
        assertEquals("-1", IccDescriptor.formatDoubleAsString(-0.6, 0, false));
    }

    @Test
    public void testFormatDoubleAsString_NoTrailingZeroes()
    {
        assertEquals("0.0", IccDescriptor.formatDoubleAsString(0.0, 7, false));
        assertEquals("1.0", IccDescriptor.formatDoubleAsString(1.0, 7, false));
        assertEquals("0.5", IccDescriptor.formatDoubleAsString(0.5, 7, false));
        assertEquals("0.1", IccDescriptor.formatDoubleAsString(0.1, 7, false));
        assertEquals("0.1234567", IccDescriptor.formatDoubleAsString(0.1234567, 7, false));
        assertEquals("0.123", IccDescriptor.formatDoubleAsString(0.1230000, 7, false));
    }

    @Test
    public void testFormatDoubleAsString_WithTrailingZeroes()
    {
        assertEquals("0.0000000", IccDescriptor.formatDoubleAsString(0.0, 7, true));
        assertEquals("1.0000000", IccDescriptor.formatDoubleAsString(1.0, 7, true));
        assertEquals("0.5000000", IccDescriptor.formatDoubleAsString(0.5, 7, true));
        assertEquals("0.1234567", IccDescriptor.formatDoubleAsString(0.1234567, 7, true));
    }

    @Test
    public void testFormatDoubleAsString_NegativeValue()
    {
        assertEquals("-0.5", IccDescriptor.formatDoubleAsString(-0.5, 7, false));
        assertEquals("-1.0", IccDescriptor.formatDoubleAsString(-1.0, 7, false));
        assertEquals("-0.5000000", IccDescriptor.formatDoubleAsString(-0.5, 7, true));
    }

    @Test
    public void testFormatDoubleAsString_VaryingPrecision()
    {
        assertEquals("0.5", IccDescriptor.formatDoubleAsString(0.5, 1, false));
        assertEquals("0.5", IccDescriptor.formatDoubleAsString(0.5, 3, false));
        assertEquals("0.500", IccDescriptor.formatDoubleAsString(0.5, 3, true));
        assertEquals("0.12346", IccDescriptor.formatDoubleAsString(0.123456789, 5, false));
    }

    @Test
    public void testTextTagDescription()
    {
        byte[] bytes = tagData(ICC_TAG_TYPE_TEXT, 11);
        bytes[8] = 'H';
        bytes[9] = 'i';
        assertEquals("Hi", description(bytes));

        for (int length = 4; length < 9; length++)
            assertNull(description(tagData(ICC_TAG_TYPE_TEXT, length)));
    }

    @Test
    public void testDescTagDescription()
    {
        byte[] bytes = tagData(ICC_TAG_TYPE_DESC, 15);
        ByteBuffer.wrap(bytes).putInt(8, 3);
        bytes[12] = 'H';
        bytes[13] = 'i';
        assertEquals("Hi", description(bytes));

        for (int stringLength : new int[]{Integer.MIN_VALUE, -1, 0, 4, Integer.MAX_VALUE}) {
            ByteBuffer.wrap(bytes).putInt(8, stringLength);
            assertNull(description(bytes));
        }
    }

    @Test
    public void testMlucTagDescription()
    {
        byte[] bytes = tagData(ICC_TAG_TYPE_MLUC, 32);
        ByteBuffer.wrap(bytes).putInt(8, 1).putInt(16, 0x656e5553).putInt(20, 4).putInt(24, 28);
        bytes[29] = 'H';
        bytes[31] = 'i';
        assertEquals("1 enUS(Hi)", description(bytes));

        for (int[] offsetAndLength : new int[][]{{-1, 4}, {28, -1}, {28, 8}, {0, Integer.MAX_VALUE}}) {
            ByteBuffer.wrap(bytes).putInt(24, offsetAndLength[0]).putInt(20, offsetAndLength[1]);
            assertNull(description(bytes));
        }
    }

    private static final int ICC_TAG_TYPE_TEXT = 0x74657874;
    private static final int ICC_TAG_TYPE_DESC = 0x64657363;
    private static final int ICC_TAG_TYPE_MLUC = 0x6d6c7563;
    private static final int TAG_SIGNATURE = 0x74616700;

    private static byte[] tagData(int iccTagType, int length)
    {
        byte[] bytes = new byte[length];
        ByteBuffer.wrap(bytes).putInt(0, iccTagType);
        return bytes;
    }

    private static String description(byte[] tagData)
    {
        ByteBuffer profile = ByteBuffer.allocate(144 + tagData.length);
        profile.putInt(0, profile.capacity());
        profile.putShort(24, (short)2026).putShort(26, (short)10).putShort(28, (short)20);
        profile.putInt(36, 0x61637370).putInt(128, 1);
        profile.putInt(132, TAG_SIGNATURE).putInt(136, 144).putInt(140, tagData.length);
        System.arraycopy(tagData, 0, profile.array(), 144, tagData.length);

        Metadata metadata = new Metadata();
        new IccReader().extract(new ByteArrayReader(profile.array()), metadata);
        IccDirectory directory = metadata.getFirstDirectoryOfType(IccDirectory.class);
        assertNotNull(directory);
        assertFalse(directory.hasErrors());
        return directory.getDescription(TAG_SIGNATURE);
    }
}
