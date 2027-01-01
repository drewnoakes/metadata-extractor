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
import com.drew.lang.Rational;
import com.drew.lang.annotations.NotNull;
import com.drew.lang.annotations.Nullable;
import com.drew.metadata.StringValue;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Processes TIFF-formatted data, calling into client code via that {@link TiffHandler} interface.
 *
 * @author Drew Noakes https://drewnoakes.com
 */
public class TiffReader
{
    /**
     * Processes a TIFF data sequence.
     *
     * @param reader the {@link RandomAccessReader} from which the data should be read
     * @param handler the {@link TiffHandler} that will coordinate processing and accept read values
     * @param tiffHeaderOffset the offset within <code>reader</code> at which the TIFF header starts
     * @throws TiffProcessingException if an error occurred during the processing of TIFF data that could not be
     *                                 ignored or recovered from
     * @throws IOException an error occurred while accessing the required data
     */
    public void processTiff(@NotNull final RandomAccessReader reader,
                            @NotNull final TiffHandler handler,
                            final int tiffHeaderOffset) throws TiffProcessingException, IOException
    {
        // This must be either "MM" or "II".
        short byteOrderIdentifier = reader.getInt16(tiffHeaderOffset);

        if (byteOrderIdentifier == 0x4d4d) { // "MM"
            reader.setMotorolaByteOrder(true);
        } else if (byteOrderIdentifier == 0x4949) { // "II"
            reader.setMotorolaByteOrder(false);
        } else {
            throw new TiffProcessingException("Unclear distinction between Motorola/Intel byte ordering: " + byteOrderIdentifier);
        }

        // Check the next two values for correctness.
        final int tiffMarker = reader.getUInt16(2 + tiffHeaderOffset);
        final boolean isBigTiff = handler.processTiffMarker(tiffMarker) == TiffStandard.BIG_TIFF;

        int firstIfdOffset;
        if (isBigTiff) {
            final int offsetByteSize = reader.getUInt16(4 + tiffHeaderOffset);
            if (offsetByteSize != 8) {
                handler.error("Unsupported BigTIFF offset byte size: " + offsetByteSize);
                return;
            }
            final int reserved = reader.getUInt16(6 + tiffHeaderOffset);
            if (reserved != 0) {
                handler.error("Unsupported BigTIFF reserved header value: " + reserved);
                return;
            }
            final long firstIfdOffsetLong = reader.getInt64(8 + tiffHeaderOffset);
            if (firstIfdOffsetLong < 0 || firstIfdOffsetLong > Integer.MAX_VALUE - (long)tiffHeaderOffset) {
                handler.error("First IFD offset is out of range: " + firstIfdOffsetLong);
                return;
            }
            firstIfdOffset = (int)(firstIfdOffsetLong + tiffHeaderOffset);
        } else {
            firstIfdOffset = reader.getInt32(4 + tiffHeaderOffset) + tiffHeaderOffset;

            // David Ekholm sent a digital camera image that has this problem
            // TODO getLength should be avoided as it causes RandomAccessStreamReader to read to the end of the stream
            if (firstIfdOffset >= reader.getLength() - 1) {
                handler.warn("First IFD offset is beyond the end of the TIFF data segment -- trying default offset");
                // First directory normally starts immediately after the offset bytes, so try that
                firstIfdOffset = tiffHeaderOffset + 2 + 2 + 4;
            }
        }

        Set<Integer> processedIfdOffsets = new HashSet<Integer>();
        processIfd(handler, reader, processedIfdOffsets, firstIfdOffset, tiffHeaderOffset, isBigTiff);
    }

    /**
     * Processes a classic (non-BigTIFF) TIFF IFD.
     * <p>
     * Sub-IFDs and follower IFDs are traversed depth-first using an explicit stack, so the number
     * of linked directories is not limited by the Java call stack.
     *
     * IFD Header:
     * <ul>
     *     <li><b>2 bytes</b> number of tags</li>
     * </ul>
     * Tag structure:
     * <ul>
     *     <li><b>2 bytes</b> tag type</li>
     *     <li><b>2 bytes</b> format code (values 1 to 12, inclusive)</li>
     *     <li><b>4 bytes</b> component count</li>
     *     <li><b>4 bytes</b> inline value, or offset pointer if too large to fit in four bytes</li>
     * </ul>
     *
     *
     * @param handler the {@link com.drew.imaging.tiff.TiffHandler} that will coordinate processing and accept read values
     * @param reader the {@link com.drew.lang.RandomAccessReader} from which the data should be read
     * @param processedIfdOffsets the set of visited IFD offsets, to avoid revisiting the same IFD in an endless loop
     * @param ifdOffset the offset within <code>reader</code> at which the IFD data starts
     * @param tiffHeaderOffset the offset within <code>reader</code> at which the TIFF header starts
     * @throws IOException an error occurred while accessing the required data
     */
    public static void processIfd(@NotNull final TiffHandler handler,
                                  @NotNull final RandomAccessReader reader,
                                  @NotNull final Set<Integer> processedIfdOffsets,
                                  final int ifdOffset,
                                  final int tiffHeaderOffset) throws IOException
    {
        processIfd(handler, reader, processedIfdOffsets, ifdOffset, tiffHeaderOffset, false);
    }

    /**
     * Processes classic TIFF or BigTIFF IFDs using depth-first, stack-based traversal.
     *
     * @param handler the handler that coordinates processing and accepts read values
     * @param reader the reader from which the data should be read
     * @param processedIfdOffsets the visited IFD offsets
     * @param ifdOffset the offset at which the IFD starts
     * @param tiffHeaderOffset the offset at which the TIFF header starts
     * @param isBigTiff whether to use 8-byte counts and offsets and 20-byte entries
     * @throws IOException an error occurred while accessing the required data
     */
    public static void processIfd(@NotNull final TiffHandler handler,
                                  @NotNull final RandomAccessReader reader,
                                  @NotNull final Set<Integer> processedIfdOffsets,
                                  final int ifdOffset,
                                  final int tiffHeaderOffset,
                                  final boolean isBigTiff) throws IOException
    {
        final int tagCountSize = isBigTiff ? 8 : 2;
        final int entrySize = isBigTiff ? 20 : 12;
        final int followerPointerSize = isBigTiff ? 8 : 4;
        final int inlineValueSize = isBigTiff ? 8 : 4;

        // Tag values are copied out of the reader, and many entries may point into the
        // same bytes, so bounding each value by the data length still allows the copies
        // to use far more memory than the TIFF data itself. Entries that share a value
        // exactly are served from a single copy (as IccReader does for shared tag data),
        // and the total bytes copied in this walk are bounded by a limit the handler
        // controls, defaulting to the data length.
        final TagValueCopies copies = new TagValueCopies(handler.getMaxTotalTagValueBytes(reader.getLength()));

        // Keep suspended tag loops and byte-order changes until their child IFDs have finished.
        Deque<IfdState> stack = new ArrayDeque<IfdState>();
        stack.push(new IfdState(ifdOffset));
        try {
            while (!stack.isEmpty()) {
                IfdState state = stack.peek();
                if (state.finished) {
                    endIfd(handler, reader, stack);
                    continue;
                }

                if (state.componentIndex < state.componentCount) {
                    while (state.componentIndex < state.componentCount) {
                        int componentIndex = state.componentIndex++;
                        if (handler.tryEnterSubIfd(state.tagId)) {
                            state.isIfdPointer = true;
                            long subDirOffset = state.ifdPointerSize == 4
                                ? reader.getInt32(state.tagValueOffset + componentIndex * 4)
                                : reader.getInt64(state.tagValueOffset + componentIndex * 8);
                            if (state.ifdPointerSize == 8
                                && (subDirOffset < 0 || subDirOffset > Integer.MAX_VALUE - (long)tiffHeaderOffset)) {
                                handler.error("Illegal sub-IFD offset: " + subDirOffset);
                                handler.endingIFD();
                                continue;
                            }
                            subDirOffset += tiffHeaderOffset;
                            if (subDirOffset < Integer.MIN_VALUE || subDirOffset > Integer.MAX_VALUE) {
                                handler.error("Illegal sub-IFD offset: " + subDirOffset);
                                handler.endingIFD();
                                continue;
                            }
                            stack.push(new IfdState((int)subDirOffset));
                            break;
                        } else {
                            state.componentIndex = state.componentCount;
                            break;
                        }
                    }
                    if (stack.peek() != state)
                        continue;
                }

                if (state.componentCount != 0) {
                    if (!state.isIfdPointer && !customProcessTag(handler, copies, state.tagValueOffset, processedIfdOffsets, tiffHeaderOffset, reader, state.tagId, state.byteCount, inlineValueSize))
                        processTag(handler, copies, state.tagId, state.tagValueOffset, state.componentCount, state.formatCode, reader, state.byteCount, inlineValueSize);
                    state.componentCount = 0;
                    state.componentIndex = 0;
                    state.isIfdPointer = false;
                }

                if (!state.initialized) {
                    state.initialized = true;
                    // check for directories we've already visited to avoid stack overflows when recursive/cyclic directory structures exist
                    if (processedIfdOffsets.contains(Integer.valueOf(state.ifdOffset))) {
                        state.finished = true;
                        continue;
                    }

                    // remember that we've visited this directory so that we don't visit it again later
                    processedIfdOffsets.add(state.ifdOffset);

                    if (state.ifdOffset >= reader.getLength() || state.ifdOffset < 0) {
                        handler.error("Ignored IFD marked to start outside data segment");
                        state.finished = true;
                        continue;
                    }

                    final long availableBytes = Math.min(reader.getLength(), (long)Integer.MAX_VALUE + 1) - state.ifdOffset;
                    if (availableBytes < tagCountSize + followerPointerSize) {
                        handler.error("Illegally sized IFD");
                        state.finished = true;
                        continue;
                    }
                    long dirTagCount = isBigTiff
                        ? reader.getInt64(state.ifdOffset)
                        : reader.getUInt16(state.ifdOffset);

                    // Some software modifies the byte order of the file, but misses some IFDs (such as makernotes).
                    // The entire test image repository doesn't contain a single IFD with more than 255 entries.
                    // Here we detect switched bytes that suggest this problem, and temporarily swap the byte order.
                    // This was discussed in GitHub issue #136.
                    if (!isBigTiff && dirTagCount > 0xFF && (dirTagCount & 0xFF) == 0) {
                        state.resetByteOrder = reader.isMotorolaByteOrder();
                        dirTagCount >>= 8;
                        reader.setMotorolaByteOrder(!reader.isMotorolaByteOrder());
                    }

                    if (dirTagCount < 0 || dirTagCount > (availableBytes - tagCountSize - followerPointerSize) / entrySize) {
                        handler.error("Illegally sized IFD");
                        state.finished = true;
                        continue;
                    }
                    state.dirTagCount = (int)dirTagCount;
                }

                //
                // Handle each tag in this directory
                //
                if (state.tagNumber < state.dirTagCount) {
                    final int tagOffset = calculateTagOffset(state.ifdOffset, state.tagNumber++, isBigTiff);
                    final int valueFieldOffset = tagOffset + 4 + (isBigTiff ? 8 : 4);

                    // 2 bytes for the tag id
                    final int tagId = reader.getUInt16(tagOffset);

                    // 2 bytes for the format code
                    final int formatCode = reader.getUInt16(tagOffset + 2);
                    final TiffDataFormat format = TiffDataFormat.fromTiffFormatCode(formatCode, isBigTiff);

                    final long componentCount = isBigTiff
                        ? reader.getInt64(tagOffset + 4)
                        : reader.getUInt32(tagOffset + 4);
                    // Reader indexes and handler callbacks use int, including for custom formats.
                    if (componentCount < 0 || componentCount > Integer.MAX_VALUE) {
                        handler.error("Illegal number of components for TIFF tag: " + componentCount);
                        continue;
                    }

                    final long byteCount;
                    if (format == null) {
                        Long byteCountOverride = handler.tryCustomProcessFormat(tagId, formatCode, componentCount);
                        if (byteCountOverride == null) {
                            // This error suggests that we are processing at an incorrect index and will generate
                            // rubbish until we go out of bounds (which may be a while).  Exit now.
                            handler.error(String.format("Invalid TIFF tag format code %d for tag 0x%04X", formatCode, tagId));
                            // TODO specify threshold as a parameter, or provide some other external control over this behaviour
                            if (++state.invalidTiffFormatCodeCount > 5) {
                                handler.error("Stopping processing as too many errors seen in TIFF IFD");
                                state.finished = true;
                            }
                            continue;
                        }
                        byteCount = byteCountOverride;
                    } else {
                        byteCount = componentCount * format.getComponentSizeBytes();
                    }

                    if (byteCount < 0 || byteCount > Integer.MAX_VALUE) {
                        handler.error("Illegal number of bytes for TIFF tag data: " + byteCount);
                        continue;
                    }

                    final long tagValueOffset;
                    if (byteCount > inlineValueSize) {
                        final long offsetVal = isBigTiff
                            ? reader.getInt64(valueFieldOffset)
                            : reader.getUInt32(valueFieldOffset);
                        if (offsetVal < 0 || offsetVal > Integer.MAX_VALUE) {
                            // Bogus pointer offset and / or byteCount value
                            handler.error("Illegal TIFF tag pointer offset");
                            continue;
                        }
                        tagValueOffset = tiffHeaderOffset + offsetVal;
                    } else {
                        tagValueOffset = valueFieldOffset;
                    }

                    if (tagValueOffset < 0 || tagValueOffset > Integer.MAX_VALUE || tagValueOffset > reader.getLength()) {
                        handler.error("Illegal TIFF tag pointer offset");
                        continue;
                    }

                    // Check that this tag isn't going to allocate outside the bounds of the data array.
                    // This addresses an uncommon OutOfMemoryError.
                    if (byteCount > reader.getLength() - tagValueOffset
                        || byteCount > (long)Integer.MAX_VALUE + 1 - tagValueOffset) {
                        handler.error("Illegal number of bytes for TIFF tag data: " + byteCount);
                        continue;
                    }

                    // Some tags point to one or more additional IFDs to process
                    int ifdPointerSize = 0;
                    if (byteCount == 4L * componentCount)
                        ifdPointerSize = 4;
                    else if (isBigTiff && byteCount == 8L * componentCount)
                        ifdPointerSize = 8;
                    if (componentCount != 0 && ifdPointerSize != 0) {
                        state.tagId = tagId;
                        state.tagValueOffset = (int)tagValueOffset;
                        state.componentCount = (int)componentCount;
                        state.byteCount = (int)byteCount;
                        state.formatCode = formatCode;
                        state.ifdPointerSize = ifdPointerSize;
                        continue;
                    }

                    // If it wasn't an IFD pointer, allow custom tag processing to occur
                    if (!customProcessTag(handler, copies, (int) tagValueOffset, processedIfdOffsets, tiffHeaderOffset, reader, tagId, (int) byteCount, inlineValueSize)) {
                        // If no custom processing occurred, process the tag in the standard fashion
                        processTag(handler, copies, tagId, (int) tagValueOffset, (int) componentCount, formatCode, reader, (int) byteCount, inlineValueSize);
                    }
                    continue;
                }

                // at the end of each IFD is an optional link to the next IFD
                state.finished = true;
                final int finalTagOffset = calculateTagOffset(state.ifdOffset, state.dirTagCount, isBigTiff);
                long nextIfdOffset = isBigTiff
                    ? reader.getInt64(finalTagOffset)
                    : reader.getInt32(finalTagOffset);
                if (nextIfdOffset != 0) {
                    if (isBigTiff && (nextIfdOffset < 0 || nextIfdOffset > Integer.MAX_VALUE - (long)tiffHeaderOffset)) {
                        handler.error("Illegal follower IFD offset: " + nextIfdOffset);
                        continue;
                    }
                    nextIfdOffset += tiffHeaderOffset;
                    if (nextIfdOffset < 0 || nextIfdOffset >= reader.getLength()) {
                        // The follower IFD pointer is out of bounds.
                        // Note this could have been caused by jhead 1.3 cropping too much
                        continue;
                    } else if (nextIfdOffset < state.ifdOffset) {
                        // TODO is this a valid restriction?
                        // The follower IFD pointer precedes the start of this directory.
                        continue;
                    }

                    if (handler.hasFollowerIfd()) {
                        stack.push(new IfdState((int)nextIfdOffset));
                    }
                }
            }
        } finally {
            while (!stack.isEmpty())
                endIfd(handler, reader, stack);
        }
    }

    private static void endIfd(@NotNull TiffHandler handler, @NotNull RandomAccessReader reader, @NotNull Deque<IfdState> stack)
    {
        IfdState state = stack.pop();
        handler.endingIFD();
        if (state.resetByteOrder != null)
            reader.setMotorolaByteOrder(state.resetByteOrder);
    }

    private static final class IfdState
    {
        final int ifdOffset;
        @Nullable Boolean resetByteOrder;
        boolean initialized;
        boolean finished;
        int dirTagCount;
        int tagNumber;
        int invalidTiffFormatCodeCount;
        int tagId;
        int tagValueOffset;
        int componentCount;
        int componentIndex;
        int byteCount;
        int formatCode;
        int ifdPointerSize;
        boolean isIfdPointer;

        IfdState(int ifdOffset)
        {
            this.ifdOffset = ifdOffset;
        }
    }

    /**
     * Offers a tag to the handler's custom processing, charging the value's bytes
     * against the copy limit if the handler takes it. Returns true when the tag
     * needs no further processing, including when it is skipped because copying
     * it would exceed the limit.
     */
    private static boolean customProcessTag(@NotNull final TiffHandler handler,
                                            @NotNull final TagValueCopies copies,
                                            final int tagValueOffset,
                                            @NotNull final Set<Integer> processedIfdOffsets,
                                            final int tiffHeaderOffset,
                                            @NotNull final RandomAccessReader reader,
                                            final int tagId,
                                            final int byteCount,
                                            final int inlineValueSize) throws IOException
    {
        // A value already copied for an earlier entry can be shared, so it is
        // not gated here; custom processing still gets first refusal on it.
        if (byteCount > inlineValueSize && !copies.hasShared(tagValueOffset, byteCount) && !copies.canCopy(handler, byteCount))
            return true;
        boolean handled = handler.customProcessTag(tagValueOffset, processedIfdOffsets, tiffHeaderOffset, reader, tagId, byteCount);
        if (handled && byteCount > inlineValueSize)
            copies.charge(byteCount);
        return handled;
    }

    private static void processTag(@NotNull final TiffHandler handler,
                                   @NotNull final TagValueCopies copies,
                                   final int tagId,
                                   final int tagValueOffset,
                                   final int componentCount,
                                   final int formatCode,
                                   @NotNull final RandomAccessReader reader,
                                   final int byteCount,
                                   final int inlineValueSize) throws IOException
    {
        if (byteCount <= inlineValueSize) {
            deliverTagValue(handler, tagId, formatCode, componentCount,
                decodeTagValue(handler, tagId, tagValueOffset, componentCount, formatCode, reader));
            return;
        }
        // Entries that share a value exactly get the same decoded instance, so
        // legitimately shared data (e.g. a profile referenced twice) is copied
        // and charged only once.
        Object shared = copies.lookup(tagValueOffset, byteCount, formatCode);
        if (shared != null) {
            deliverTagValue(handler, tagId, formatCode, componentCount, shared);
            return;
        }
        if (!copies.canCopy(handler, byteCount))
            return;
        copies.charge(byteCount);
        Object value = decodeTagValue(handler, tagId, tagValueOffset, componentCount, formatCode, reader);
        if (value != null)
            copies.store(tagValueOffset, byteCount, formatCode, value);
        deliverTagValue(handler, tagId, formatCode, componentCount, value);
    }

    @Nullable
    private static Object decodeTagValue(@NotNull final TiffHandler handler,
                                         final int tagId,
                                         final int tagValueOffset,
                                         final int componentCount,
                                         final int formatCode,
                                         @NotNull final RandomAccessReader reader) throws IOException
    {
        switch (formatCode) {
            case TiffDataFormat.CODE_UNDEFINED:
                // this includes exif user comments
                return reader.getBytes(tagValueOffset, componentCount);
            case TiffDataFormat.CODE_STRING:
                return reader.getNullTerminatedStringValue(tagValueOffset, componentCount, null);
            case TiffDataFormat.CODE_RATIONAL_S:
                if (componentCount == 1) {
                    return new Rational(reader.getInt32(tagValueOffset), reader.getInt32(tagValueOffset + 4));
                } else if (componentCount > 1) {
                    Rational[] array = new Rational[componentCount];
                    for (int i = 0; i < componentCount; i++)
                        array[i] = new Rational(reader.getInt32(tagValueOffset + (8 * i)), reader.getInt32(tagValueOffset + 4 + (8 * i)));
                    return array;
                }
                return null;
            case TiffDataFormat.CODE_RATIONAL_U:
                if (componentCount == 1) {
                    return new Rational(reader.getUInt32(tagValueOffset), reader.getUInt32(tagValueOffset + 4));
                } else if (componentCount > 1) {
                    Rational[] array = new Rational[componentCount];
                    for (int i = 0; i < componentCount; i++)
                        array[i] = new Rational(reader.getUInt32(tagValueOffset + (8 * i)), reader.getUInt32(tagValueOffset + 4 + (8 * i)));
                    return array;
                }
                return null;
            case TiffDataFormat.CODE_SINGLE:
                if (componentCount == 1) {
                    return Float.valueOf(reader.getFloat32(tagValueOffset));
                } else if (componentCount > 1) {
                    float[] array = new float[componentCount];
                    for (int i = 0; i < componentCount; i++)
                        array[i] = reader.getFloat32(tagValueOffset + (i * 4));
                    return array;
                }
                return null;
            case TiffDataFormat.CODE_DOUBLE:
                if (componentCount == 1) {
                    return Double.valueOf(reader.getDouble64(tagValueOffset));
                } else if (componentCount > 1) {
                    double[] array = new double[componentCount];
                    for (int i = 0; i < componentCount; i++)
                        array[i] = reader.getDouble64(tagValueOffset + (i * 8));
                    return array;
                }
                return null;
            case TiffDataFormat.CODE_INT8_S:
                if (componentCount == 1) {
                    return Byte.valueOf(reader.getInt8(tagValueOffset));
                } else if (componentCount > 1) {
                    byte[] array = new byte[componentCount];
                    for (int i = 0; i < componentCount; i++)
                        array[i] = reader.getInt8(tagValueOffset + i);
                    return array;
                }
                return null;
            case TiffDataFormat.CODE_INT8_U:
                if (componentCount == 1) {
                    return Short.valueOf(reader.getUInt8(tagValueOffset));
                } else if (componentCount > 1) {
                    short[] array = new short[componentCount];
                    for (int i = 0; i < componentCount; i++)
                        array[i] = reader.getUInt8(tagValueOffset + i);
                    return array;
                }
                return null;
            case TiffDataFormat.CODE_INT16_S:
                if (componentCount == 1) {
                    return Integer.valueOf(reader.getInt16(tagValueOffset));
                } else if (componentCount > 1) {
                    short[] array = new short[componentCount];
                    for (int i = 0; i < componentCount; i++)
                        array[i] = reader.getInt16(tagValueOffset + (i * 2));
                    return array;
                }
                return null;
            case TiffDataFormat.CODE_INT16_U:
                if (componentCount == 1) {
                    return Integer.valueOf(reader.getUInt16(tagValueOffset));
                } else if (componentCount > 1) {
                    int[] array = new int[componentCount];
                    for (int i = 0; i < componentCount; i++)
                        array[i] = reader.getUInt16(tagValueOffset + (i * 2));
                    return array;
                }
                return null;
            case TiffDataFormat.CODE_INT32_S:
                // NOTE 'long' in this case means 32 bit, not 64
                if (componentCount == 1) {
                    return Integer.valueOf(reader.getInt32(tagValueOffset));
                } else if (componentCount > 1) {
                    int[] array = new int[componentCount];
                    for (int i = 0; i < componentCount; i++)
                        array[i] = reader.getInt32(tagValueOffset + (i * 4));
                    return array;
                }
                return null;
            case TiffDataFormat.CODE_INT32_U:
                // NOTE 'long' in this case means 32 bit, not 64
                if (componentCount == 1) {
                    return Long.valueOf(reader.getUInt32(tagValueOffset));
                } else if (componentCount > 1) {
                    long[] array = new long[componentCount];
                    for (int i = 0; i < componentCount; i++)
                        array[i] = reader.getUInt32(tagValueOffset + (i * 4));
                    return array;
                }
                return null;
            case TiffDataFormat.CODE_INT64_S:
                if (componentCount == 1) {
                    return Long.valueOf(reader.getInt64(tagValueOffset));
                } else if (componentCount > 1) {
                    long[] array = new long[componentCount];
                    for (int i = 0; i < componentCount; i++)
                        array[i] = reader.getInt64(tagValueOffset + (i * 8));
                    return array;
                }
                return null;
            case TiffDataFormat.CODE_INT64_U:
            case TiffDataFormat.CODE_IFD8:
                if (componentCount == 1) {
                    return Long.valueOf(reader.getInt64(tagValueOffset));
                } else if (componentCount > 1) {
                    long[] array = new long[componentCount];
                    for (int i = 0; i < componentCount; i++)
                        array[i] = reader.getInt64(tagValueOffset + (i * 8));
                    return array;
                }
                return null;
            default:
                handler.error(String.format("Invalid TIFF tag format code %d for tag 0x%04X", formatCode, tagId));
                return null;
        }
    }

    private static void deliverTagValue(@NotNull final TiffHandler handler,
                                        final int tagId,
                                        final int formatCode,
                                        final int componentCount,
                                        @Nullable final Object value)
    {
        if (value == null)
            return;
        switch (formatCode) {
            case TiffDataFormat.CODE_UNDEFINED:
                handler.setByteArray(tagId, (byte[])value);
                break;
            case TiffDataFormat.CODE_STRING:
                handler.setString(tagId, (StringValue)value);
                break;
            case TiffDataFormat.CODE_RATIONAL_S:
            case TiffDataFormat.CODE_RATIONAL_U:
                if (componentCount == 1)
                    handler.setRational(tagId, (Rational)value);
                else
                    handler.setRationalArray(tagId, (Rational[])value);
                break;
            case TiffDataFormat.CODE_SINGLE:
                if (componentCount == 1)
                    handler.setFloat(tagId, ((Float)value).floatValue());
                else
                    handler.setFloatArray(tagId, (float[])value);
                break;
            case TiffDataFormat.CODE_DOUBLE:
                if (componentCount == 1)
                    handler.setDouble(tagId, ((Double)value).doubleValue());
                else
                    handler.setDoubleArray(tagId, (double[])value);
                break;
            case TiffDataFormat.CODE_INT8_S:
                if (componentCount == 1)
                    handler.setInt8s(tagId, ((Byte)value).byteValue());
                else
                    handler.setInt8sArray(tagId, (byte[])value);
                break;
            case TiffDataFormat.CODE_INT8_U:
                if (componentCount == 1)
                    handler.setInt8u(tagId, ((Short)value).shortValue());
                else
                    handler.setInt8uArray(tagId, (short[])value);
                break;
            case TiffDataFormat.CODE_INT16_S:
                if (componentCount == 1)
                    handler.setInt16s(tagId, ((Integer)value).intValue());
                else
                    handler.setInt16sArray(tagId, (short[])value);
                break;
            case TiffDataFormat.CODE_INT16_U:
                if (componentCount == 1)
                    handler.setInt16u(tagId, ((Integer)value).intValue());
                else
                    handler.setInt16uArray(tagId, (int[])value);
                break;
            case TiffDataFormat.CODE_INT32_S:
                if (componentCount == 1)
                    handler.setInt32s(tagId, ((Integer)value).intValue());
                else
                    handler.setInt32sArray(tagId, (int[])value);
                break;
            case TiffDataFormat.CODE_INT32_U:
                if (componentCount == 1)
                    handler.setInt32u(tagId, ((Long)value).longValue());
                else
                    handler.setInt32uArray(tagId, (long[])value);
                break;
            case TiffDataFormat.CODE_INT64_S:
                if (componentCount == 1)
                    handler.setInt64s(tagId, ((Long)value).longValue());
                else
                    handler.setInt64sArray(tagId, (long[])value);
                break;
            case TiffDataFormat.CODE_INT64_U:
            case TiffDataFormat.CODE_IFD8:
                if (componentCount == 1)
                    handler.setInt64u(tagId, ((Long)value).longValue());
                else
                    handler.setInt64uArray(tagId, (long[])value);
                break;
            default:
                break;
        }
    }

    /**
     * Tracks tag values copied during one IFD walk: exact duplicates are shared
     * rather than copied again, and the total copied bytes are bounded by the
     * handler's limit.
     */
    private static final class TagValueCopies
    {
        private final long _limit;
        private long _copied;
        private boolean _limitErrorReported;
        private final Map<Long, CachedTagValue> _sharedValues = new HashMap<Long, CachedTagValue>();

        TagValueCopies(long limit)
        {
            _limit = Math.max(0, limit);
        }

        boolean canCopy(@NotNull TiffHandler handler, int byteCount)
        {
            if (byteCount <= _limit - _copied)
                return true;
            if (!_limitErrorReported) {
                handler.error("TIFF tag values exceed total copy limit of " + _limit + " bytes; remaining large tags skipped");
                _limitErrorReported = true;
            }
            return false;
        }

        void charge(int byteCount)
        {
            _copied += byteCount;
        }

        boolean hasShared(int offset, int byteCount)
        {
            return _sharedValues.containsKey(key(offset, byteCount));
        }

        @Nullable
        Object lookup(int offset, int byteCount, int formatCode)
        {
            CachedTagValue cached = _sharedValues.get(key(offset, byteCount));
            return cached != null && cached.formatCode == formatCode ? cached.value : null;
        }

        void store(int offset, int byteCount, int formatCode, @NotNull Object value)
        {
            _sharedValues.put(key(offset, byteCount), new CachedTagValue(formatCode, value));
        }

        private static Long key(int offset, int byteCount)
        {
            return Long.valueOf(((long)offset << 32) | (byteCount & 0xFFFFFFFFL));
        }
    }

    private static final class CachedTagValue
    {
        final int formatCode;
        final Object value;

        CachedTagValue(int formatCode, @NotNull Object value)
        {
            this.formatCode = formatCode;
            this.value = value;
        }
    }

    /**
     * Determine the offset of a given tag within the specified IFD.
     *
     * @param ifdStartOffset the offset at which the IFD starts
     * @param entryNumber    the zero-based entry number
     * @param isBigTiff      whether the IFD uses the BigTIFF layout
     */
    private static int calculateTagOffset(int ifdStartOffset, int entryNumber, boolean isBigTiff)
    {
        return isBigTiff
            ? ifdStartOffset + 8 + 20 * entryNumber
            : ifdStartOffset + 2 + 12 * entryNumber;
    }
}
