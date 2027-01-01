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
package com.drew.imaging.isobmff;

import com.drew.lang.annotations.NotNull;
import org.junit.Test;

import java.io.EOFException;
import java.io.IOException;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class SeekingSequentialReaderTest
{
    private static SeekingSequentialReader reader(final byte[] bytes) throws IOException
    {
        return new SeekingSequentialReader(new IsoInput.Seekable()
        {
            @Override
            public long length()
            {
                return bytes.length;
            }

            @Override
            public void read(long position, @NotNull byte[] buffer, int offset, int count)
            {
                System.arraycopy(bytes, (int) position, buffer, offset, count);
            }
        });
    }

    @Test
    public void testReadsAndSkips() throws Exception
    {
        SeekingSequentialReader reader = reader(new byte[] {1, 2, 3, 4, 5});
        assertEquals(1, reader.getByte());
        reader.skip(2);
        assertArrayEquals(new byte[] {4, 5}, reader.getBytes(2));
        assertEquals(5, reader.getPosition());
        assertEquals(0, reader.available());
    }

    @Test
    public void testReadPastTheEndFailsBeforeAllocating() throws Exception
    {
        SeekingSequentialReader reader = reader(new byte[] {1, 2, 3});
        for (int count : new int[] {4, Integer.MAX_VALUE}) {
            try {
                reader.getBytes(count);
                fail("Expected an EOFException for " + count);
            } catch (EOFException expected) {
                assertEquals(0, reader.getPosition());
            }
        }
    }

    @Test
    public void testInvalidReadArgumentsDoNotAdvancePosition() throws Exception
    {
        SeekingSequentialReader reader = reader(new byte[] {1, 2, 3});
        try {
            reader.getBytes(-1);
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {}
        for (int[] range : new int[][] {{-1, 1}, {0, -1}}) {
            try {
                reader.getBytes(new byte[2], range[0], range[1]);
                fail("Expected IllegalArgumentException");
            } catch (IllegalArgumentException expected) {}
        }
        for (int[] range : new int[][] {{1, 2}, {Integer.MAX_VALUE, 1}, {0, Integer.MAX_VALUE}, {3, 0}}) {
            try {
                reader.getBytes(new byte[2], range[0], range[1]);
                fail("Expected IndexOutOfBoundsException");
            } catch (IndexOutOfBoundsException expected) {}
        }
        assertEquals(0, reader.getPosition());
        assertEquals(1, reader.getByte());
    }
}
