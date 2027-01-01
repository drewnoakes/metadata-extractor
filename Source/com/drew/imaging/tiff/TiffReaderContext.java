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
package com.drew.imaging.tiff;

import com.drew.lang.RandomAccessReader;
import com.drew.lang.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * State shared by one walk of TIFF data by {@link TiffReader}, including the nested IFDs that handlers
 * process, such as makernotes.
 * <p>
 * {@link TiffReader#processTiff} creates one context per walk. Pass the same instance to nested
 * {@link TiffReader#processIfd} calls so the whole walk shares its state.
 * <p>
 * The context records the byte range of every out-of-line tag value read during the walk. Two values may
 * not share any byte, so each byte of the data is read as a value at most once, however many IFD entries
 * point at it. A tag whose value is itself a structure the walk descends into, such as a makernote, is a
 * <em>container</em>: while it is open, values inside it may be read, but once it closes its whole range
 * is claimed and later values may not overlap it.
 */
public final class TiffReaderContext
{
    /** Returned by {@link #claimValue} when the range was free and is now claimed. */
    public static final int CLAIMED = -1;

    @NotNull
    private final RandomAccessReader _reader;

    @NotNull
    private final Set<Integer> _visitedIfdOffsets = new HashSet<Integer>();

    /** Claimed value ranges, keyed by absolute start, each value holding {end, tagId}. Ranges are disjoint. */
    @NotNull
    private final TreeMap<Long, long[]> _values = new TreeMap<Long, long[]>();

    /** Ranges of closed containers, keyed by absolute start, each value holding {end, tagId}. Ranges are disjoint. */
    @NotNull
    private final TreeMap<Long, long[]> _closedContainers = new TreeMap<Long, long[]>();

    /** Containers currently being processed, innermost first, each holding {start, end, tagId}. */
    @NotNull
    private final Deque<long[]> _openContainers = new ArrayDeque<long[]>();

    /**
     * @param reader the reader from which the walk reads the TIFF data, including any nested IFDs
     */
    public TiffReaderContext(@NotNull RandomAccessReader reader)
    {
        _reader = reader;
    }

    /**
     * Gets the reader from which the walk reads the TIFF data. Its byte order may change during the walk.
     *
     * @return the reader
     */
    @NotNull
    public RandomAccessReader getReader()
    {
        return _reader;
    }

    /**
     * Records a visit to the IFD at {@code ifdOffset}, so cyclic or repeated directory pointers are not followed again.
     *
     * @param ifdOffset the offset of the IFD within the reader
     * @return {@code true} if the IFD had not been visited before, otherwise {@code false}
     */
    public boolean tryVisitIfd(int ifdOffset)
    {
        return _visitedIfdOffsets.add(ifdOffset);
    }

    /**
     * Claims the bytes of an out-of-line tag value, unless they overlap a value already claimed or a closed container.
     *
     * @param offset the offset of the value within the reader
     * @param length the number of bytes in the value
     * @param tagId the tag whose value this is, reported if a later value overlaps it
     * @return {@link #CLAIMED} if the range is now claimed, otherwise the ID of the tag whose value or container
     *         it overlaps
     */
    public int claimValue(int offset, int length, int tagId)
    {
        if (length <= 0)
            return CLAIMED;
        long start = _reader.toUnshiftedOffset(offset);
        long end = start + length;

        // Report the enclosing container in preference to a value inside it.
        long[] conflict = findOverlap(_closedContainers, start, end);
        if (conflict == null)
            conflict = findOverlap(_values, start, end);
        if (conflict != null)
            return (int)conflict[1];

        _values.put(start, new long[] { end, tagId });
        return CLAIMED;
    }

    /**
     * Marks a value claimed by {@link #claimValue} as a container, whose contents the walk is about to read.
     * Values inside it may be claimed until the matching {@link #exitContainer()}, after which its whole range
     * is claimed.
     *
     * @param offset the offset of the container within the reader
     * @param length the number of bytes in the container
     * @param tagId the tag whose value is the container
     */
    public void enterContainer(int offset, int length, int tagId)
    {
        long start = _reader.toUnshiftedOffset(offset);
        long end = start + Math.max(0, length);
        long[] value = _values.get(start);
        if (value != null && value[0] == end)
            _values.remove(start);
        _openContainers.push(new long[] { start, end, tagId });
    }

    /** Closes the innermost container opened by {@link #enterContainer}, claiming its whole range. */
    public void exitContainer()
    {
        long[] container = _openContainers.pop();
        long start = container[0];
        long end = container[1];
        if (end <= start)
            return;

        // Closed containers may overlap containers nested in them, so merge into one disjoint range.
        Map.Entry<Long, long[]> entry;
        while ((entry = firstOverlap(_closedContainers, start, end)) != null) {
            _closedContainers.remove(entry.getKey());
            start = Math.min(start, entry.getKey());
            end = Math.max(end, entry.getValue()[0]);
        }
        _closedContainers.put(start, new long[] { end, container[2] });
    }

    private static long[] findOverlap(@NotNull TreeMap<Long, long[]> ranges, long start, long end)
    {
        Map.Entry<Long, long[]> entry = firstOverlap(ranges, start, end);
        return entry == null ? null : entry.getValue();
    }

    private static Map.Entry<Long, long[]> firstOverlap(@NotNull TreeMap<Long, long[]> ranges, long start, long end)
    {
        Map.Entry<Long, long[]> before = ranges.floorEntry(start);
        if (before != null && before.getValue()[0] > start)
            return before;
        Map.Entry<Long, long[]> after = ranges.higherEntry(start);
        if (after != null && after.getKey() < end)
            return after;
        return null;
    }
}
