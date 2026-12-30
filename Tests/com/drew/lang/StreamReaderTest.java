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
import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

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
        com.sun.management.ThreadMXBean threads = allocationAccounting();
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
    public void testGrowthDoesNotNearlyDoubleThePayload() throws IOException
    {
        com.sun.management.ThreadMXBean threads = allocationAccounting();
        long thread = Thread.currentThread().getId();
        // one past a power of two: plain doubling would hold a full-size array while allocating the result
        int count = 16 * 1024 * 1024 + 1;
        StreamReader reader = new StreamReader(unsized(new byte[count], Integer.MAX_VALUE));
        long before = threads.getThreadAllocatedBytes(thread);
        byte[] read = reader.getBytes(count);
        long allocated = threads.getThreadAllocatedBytes(thread) - before;
        assertEquals(count, read.length);
        // halving sizes sum to 2x the payload; doubling to a power of two and then one more byte sums to 3x
        assertTrue("allocated " + allocated + " bytes for " + count, allocated < 2.5 * count);
    }

    @Test
    public void testAvailableCountIsAllocatedOnce() throws IOException
    {
        com.sun.management.ThreadMXBean threads = allocationAccounting();
        long thread = Thread.currentThread().getId();
        int count = 16 * 1024 * 1024 + 1;
        StreamReader reader = new StreamReader(new ByteArrayInputStream(new byte[count]));
        long before = threads.getThreadAllocatedBytes(thread);
        byte[] read = reader.getBytes(count);
        long allocated = threads.getThreadAllocatedBytes(thread) - before;
        assertEquals(count, read.length);
        assertTrue("allocated " + allocated + " bytes for " + count, allocated < 1.25 * count);
    }

    private static com.sun.management.ThreadMXBean allocationAccounting()
    {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) bean;
        assumeTrue(threads.isThreadAllocatedMemorySupported() && threads.isThreadAllocatedMemoryEnabled());
        return threads;
    }

    @Test
    public void testGetBytesAcrossGrowthSteps() throws IOException
    {
        int trusted = 1024 * 1024;
        byte[] data = new byte[5 * trusted];
        new Random(42).nextBytes(data);
        for (int count : new int[]{0, 1, trusted, trusted + 1, 2 * trusted + 1, 4 * trusted - 1, data.length}) {
            StreamReader reader = new StreamReader(unsized(data, 4093));
            byte[] read = reader.getBytes(count);
            assertArrayEquals(Arrays.copyOf(data, count), read);
            assertEquals(count, reader.getPosition());
        }
        StreamReader reader = new StreamReader(new ByteArrayInputStream(data));
        assertArrayEquals(data, reader.getBytes(data.length));
    }

    /** A stream that reports nothing available and returns at most {@code maxRead} bytes per read. */
    private static InputStream unsized(byte[] data, final int maxRead)
    {
        return new FilterInputStream(new ByteArrayInputStream(data))
        {
            @Override
            public int read(byte[] b, int off, int len) throws IOException
            {
                return super.read(b, off, Math.min(len, maxRead));
            }

            @Override
            public int available()
            {
                return 0;
            }
        };
    }

    @Override
    protected SequentialReader createReader(byte[] bytes)
    {
        return new StreamReader(new ByteArrayInputStream(bytes));
    }
}
