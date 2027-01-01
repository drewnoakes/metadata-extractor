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
import com.drew.lang.annotations.Nullable;

import java.io.IOException;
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
 * The context records the byte range of every out-of-line tag value read during the walk, so that values
 * which overlap data already read can be reported. Such values are still read, because writers commonly declare
 * values longer than they are, but only until overlapping values total the data length, so a small file
 * cannot consume memory far beyond its size however many IFD entries point at the same data.
 * <p>
 * A tag whose value is itself a structure the walk descends into, such as a makernote, is a <em>container</em>:
 * while it is open, values inside it may be read, but once it closes its whole range is claimed. A container
 * that exactly repeats one already read is not read again.
 */
public final class TiffReaderContext
{
    @NotNull
    private final RandomAccessReader _reader;

    @NotNull
    private final Set<Integer> _visitedIfdOffsets = new HashSet<Integer>();

    /** Claimed value ranges, keyed by absolute start. Ranges are disjoint. */
    @NotNull
    private final TreeMap<Long, Range> _values = new TreeMap<Long, Range>();

    /** Ranges of closed containers, keyed by absolute start. Ranges are disjoint. */
    @NotNull
    private final TreeMap<Long, Range> _closedContainers = new TreeMap<Long, Range>();

    /** Containers currently being processed, innermost first. */
    @NotNull
    private final Deque<Range> _openContainers = new ArrayDeque<Range>();

    /** How many more bytes of overlapping values may be read; set to the data length when first needed. */
    private long _overlapBytesRemaining = -1;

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
     * @param directoryName the name of the directory the tag belongs to, since tag IDs are only unique within a
     *                      directory, or {@code null} if unknown
     * @return {@code null} if the range is now claimed, otherwise a description of the tag whose value or container
     *         it overlaps, such as {@code "tag 0x927C in Exif SubIFD"}
     */
    @Nullable
    public String claimValue(int offset, int length, int tagId, @Nullable String directoryName)
    {
        if (length <= 0)
            return null;
        long start = _reader.toUnshiftedOffset(offset);
        long end = start + length;

        // Report the enclosing container in preference to a value inside it.
        Range conflict = findOverlap(_closedContainers, start, end);
        if (conflict == null)
            conflict = findOverlap(_values, start, end);
        if (conflict != null)
            return conflict.describe();

        _values.put(start, new Range(start, end, tagId, directoryName));
        return null;
    }

    /**
     * Determines whether a value exactly repeats a closed container: the same bytes, opened by the same tag in a
     * directory of the same name. Such a value would be parsed into the same structure again, so need not be read.
     *
     * @param offset the offset of the value within the reader
     * @param length the number of bytes in the value
     * @param tagId the tag whose value this is
     * @param directoryName the name of the directory the tag belongs to, or {@code null} if unknown
     * @return {@code true} if the value repeats a container already read
     */
    public boolean isRepeatedContainer(int offset, int length, int tagId, @Nullable String directoryName)
    {
        long start = _reader.toUnshiftedOffset(offset);
        Range closed = _closedContainers.get(start);
        return closed != null
            && closed.end == start + Math.max(0, length)
            && closed.tagId == tagId
            && (closed.directoryName == null ? directoryName == null : closed.directoryName.equals(directoryName));
    }

    /**
     * Allows a value that overlaps data already read to be read anyway, if the total length of such values stays
     * within the data length. Writers commonly declare values longer than they are, so overlaps are usually
     * harmless, but unlimited re-reading would let a small file consume memory far beyond its size.
     *
     * @param length the number of bytes in the overlapping value
     * @return {@code true} if the value may be read; once this returns {@code false}, it does so for the rest of
     *         the walk
     * @throws IOException if the data length cannot be determined
     */
    public boolean tryReadOverlap(int length) throws IOException
    {
        if (_overlapBytesRemaining < 0)
            _overlapBytesRemaining = _reader.getLength();
        if (length > _overlapBytesRemaining) {
            _overlapBytesRemaining = 0;
            return false;
        }
        _overlapBytesRemaining -= length;
        return true;
    }

    /**
     * Marks a value claimed by {@link #claimValue} as a container, whose contents the walk is about to read.
     * Values inside it may be claimed until the matching {@link #exitContainer()}, after which its whole range
     * is claimed.
     *
     * @param offset the offset of the container within the reader
     * @param length the number of bytes in the container
     * @param tagId the tag whose value is the container
     * @param directoryName the name of the directory the tag belongs to, or {@code null} if unknown
     * @return {@code true} if the container is open and its contents should be read, or {@code false} if it
     *         {@linkplain #isRepeatedContainer repeats a container already read}, in which case it is not opened
     */
    public boolean enterContainer(int offset, int length, int tagId, @Nullable String directoryName)
    {
        if (isRepeatedContainer(offset, length, tagId, directoryName))
            return false;
        long start = _reader.toUnshiftedOffset(offset);
        long end = start + Math.max(0, length);
        Range value = _values.get(start);
        if (value != null && value.end == end)
            _values.remove(start);
        _openContainers.push(new Range(start, end, tagId, directoryName));
        return true;
    }

    /** Closes the innermost container opened by {@link #enterContainer}, claiming its whole range. */
    public void exitContainer()
    {
        Range container = _openContainers.pop();
        long start = container.start;
        long end = container.end;
        if (end <= start)
            return;

        // Closed containers may overlap containers nested in them, so merge into one disjoint range.
        Map.Entry<Long, Range> entry;
        while ((entry = firstOverlap(_closedContainers, start, end)) != null) {
            _closedContainers.remove(entry.getKey());
            start = Math.min(start, entry.getValue().start);
            end = Math.max(end, entry.getValue().end);
        }
        _closedContainers.put(start, new Range(start, end, container.tagId, container.directoryName));
    }

    @Nullable
    private static Range findOverlap(@NotNull TreeMap<Long, Range> ranges, long start, long end)
    {
        Map.Entry<Long, Range> entry = firstOverlap(ranges, start, end);
        return entry == null ? null : entry.getValue();
    }

    @Nullable
    private static Map.Entry<Long, Range> firstOverlap(@NotNull TreeMap<Long, Range> ranges, long start, long end)
    {
        Map.Entry<Long, Range> before = ranges.floorEntry(start);
        if (before != null && before.getValue().end > start)
            return before;
        Map.Entry<Long, Range> after = ranges.higherEntry(start);
        if (after != null && after.getKey() < end)
            return after;
        return null;
    }

    /** A claimed byte range and the tag that claimed it. */
    private static final class Range
    {
        final long start;
        final long end;
        final int tagId;
        @Nullable
        final String directoryName;

        Range(long start, long end, int tagId, @Nullable String directoryName)
        {
            this.start = start;
            this.end = end;
            this.tagId = tagId;
            this.directoryName = directoryName;
        }

        @NotNull
        String describe()
        {
            return directoryName == null
                ? String.format("tag 0x%04X", tagId)
                : String.format("tag 0x%04X in %s", tagId, directoryName);
        }
    }
}