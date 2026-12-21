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
package com.drew.lang;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * @author Drew Noakes https://drewnoakes.com
 */
public class StreamReaderTest extends SequentialAccessTestBase
{
    @SuppressWarnings({"ConstantConditions"})
    @Test(expected = NullPointerException.class)
    public void testConstructWithNullStreamThrows()
    {
        new StreamReader(null);
    }

    @Test
    public void testCountLargerThanTheInputIsNotAllocated() throws IOException
    {
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().getId();
        StreamReader reader = new StreamReader(new ByteArrayInputStream(new byte[10]));
        long before = threads.getThreadAllocatedBytes(thread);
        try {
            reader.getBytes(512 * 1024 * 1024);
            fail("expected EOFException");
        } catch (EOFException expected) {
        }
        long allocated = threads.getThreadAllocatedBytes(thread) - before;
        assertTrue("allocated " + allocated + " bytes for a 10-byte input", allocated < 4 * 1024 * 1024);
        assertEquals(0, reader.getPosition());
    }

    @Test
    public void testGetBytesAcrossGrowthSteps() throws IOException
    {
        byte[] data = new byte[300 * 1024];
        new Random(42).nextBytes(data);
        for (int count : new int[]{0, 1, 64 * 1024, 64 * 1024 + 1, data.length}) {
            StreamReader reader = new StreamReader(oneByteAtATime(data));
            byte[] read = reader.getBytes(count);
            assertEquals(count, read.length);
            for (int i = 0; i < count; i++)
                assertEquals(data[i], read[i]);
            assertEquals(count, reader.getPosition());
        }
        StreamReader reader = new StreamReader(new ByteArrayInputStream(data));
        assertArrayEquals(data, reader.getBytes(data.length));
    }

    private static InputStream oneByteAtATime(byte[] data)
    {
        return new FilterInputStream(new ByteArrayInputStream(data))
        {
            @Override
            public int read(byte[] b, int off, int len) throws IOException
            {
                return super.read(b, off, Math.min(len, 1));
            }
        };
    }

    @Override
    protected SequentialReader createReader(byte[] bytes)
    {
        return new StreamReader(new ByteArrayInputStream(bytes));
    }
}
