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

import com.drew.lang.SequentialByteArrayReader;
import com.drew.lang.SequentialReader;
import com.drew.lang.StreamReader;
import com.drew.lang.annotations.NotNull;
import com.drew.lang.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

/**
 * Iterates an ISO Base Media File Format (ISOBMFF) box sequence.
 * <p>
 * Handles standard 32-bit sizes, 64-bit large sizes ({@code size == 1}), boxes that extend
 * to the end of their container or input ({@code size == 0}), and {@code uuid} boxes whose
 * 16-byte usertype is parsed into {@link IsoBox#usertype}.
 * <p>
 * Nothing of a box's payload is read unless the caller asks for it: {@link #payload()} gives
 * a reader limited to the payload, {@link #payloadBytes()} reads it into an array, and
 * {@link #children()} iterates the boxes inside it. Whatever is left unread is skipped by the
 * next call to {@link #next()}.
 * <p>
 * Any {@link IOException} means the sequence cannot be read further at this level. The
 * enclosing iterator stays usable: its next call to {@link #next()} skips to the end of the
 * container.
 */
public final class IsoBoxIterator
{
    /** The deepest nesting {@link #children()} allows. */
    public static final int MAX_DEPTH = 64;
    static final int MAX_EOF_PAYLOAD_SIZE = 16 * 1024 * 1024;

    @NotNull
    private final SequentialReader _reader;
    private final long _end;
    private final int _depth;
    @Nullable
    private final IsoBox _container;

    @Nullable
    private IsoBox _box;
    private long _payloadEnd;
    @Nullable
    private BoundedSequentialReader _payload;
    private boolean _done;
    /** The header of the first box, when it was read before the iteration started. */
    @Nullable
    private byte[] _firstHeader;

    /**
     * Iterates the boxes in {@code inputStream} up to its end. The stream is read with
     * Motorola (big-endian) byte order, which is mandatory for ISOBMFF.
     */
    public IsoBoxIterator(@NotNull InputStream inputStream)
    {
        this(motorola(new StreamReader(inputStream)), -1, 0);
    }

    /**
     * Iterates the boxes in {@code bytes} from index {@code from} up to index {@code to}.
     * Box offsets are indexes into {@code bytes}.
     */
    public IsoBoxIterator(@NotNull byte[] bytes, int from, int to)
    {
        this(new SequentialByteArrayReader(bytes, checkRange(bytes, from, to)), to, 0);
    }

    private static int checkRange(@NotNull byte[] bytes, int from, int to)
    {
        if (from < 0 || from > to || to > bytes.length)
            throw new IllegalArgumentException("Invalid range " + from + " to " + to + " of " + bytes.length + " bytes");
        return from;
    }

    /**
     * Iterates the boxes from the current position of {@code reader} up to the absolute
     * position {@code end}, or to the end of input when {@code end == -1}. The reader is
     * switched to Motorola (big-endian) byte order.
     */
    public IsoBoxIterator(@NotNull SequentialReader reader, long end)
    {
        this(motorola(reader), end, 0);
    }

    /** As {@link #IsoBoxIterator(SequentialReader, long)}, for boxes {@code depth} levels below the top level. */
    IsoBoxIterator(@NotNull SequentialReader reader, long end, int depth)
    {
        this(reader, end, depth, null);
    }

    private IsoBoxIterator(@NotNull SequentialReader reader, long end, int depth, @Nullable IsoBox container)
    {
        _reader = reader;
        _end = end;
        _depth = depth;
        _container = container;
    }

    private static SequentialReader motorola(SequentialReader reader)
    {
        reader.setMotorolaByteOrder(true);
        return reader;
    }

    /**
     * Moves to the next box, skipping what is left of the current one. A box that extends to
     * the end of input ends the sequence and is not skipped.
     *
     * @return the next box, or {@code null} at the end of the sequence
     * @throws IOException if a box header is truncated or invalid, or the input fails
     */
    @Nullable
    public IsoBox next() throws IOException
    {
        if (_done)
            return null;
        if (_box != null) {
            IsoBox previous = _box;
            _box = null;
            _payload = null;
            if (_payloadEnd == -1) {
                _done = true;
                return null;
            }
            long remaining = _payloadEnd - _reader.getPosition();
            if (remaining > 0) {
                _done = true;
                if (!skipVerified(_reader, remaining))
                    throw truncated(previous);
                _done = false;
            }
        }
        long start = _reader.getPosition();
        if (_firstHeader == null && _end != -1 && start >= _end) {
            _done = true;
            return null;
        }
        _done = true;
        IsoBox box;
        try {
            if (_firstHeader != null) {
                byte[] header = _firstHeader;
                _firstHeader = null;
                box = new IsoBox(_reader, _end, start - header.length, header);
            } else if (_end != -1) {
                if (endsWithQuickTimeTerminator(start))
                    return null;
                box = new IsoBox(_reader, _end);
            } else {
                byte[] header = new byte[8];
                header[0] = _reader.getByte();
                int rest = _reader.getBytesUpTo(header, 1, 7);
                if (rest == 3 && header[0] == 0 && header[1] == 0 && header[2] == 0 && header[3] == 0) {
                    try {
                        _reader.getByte();
                    } catch (TruncatedInputException e) {
                        throw e;
                    } catch (EOFException e) {
                        return null;
                    }
                    throw new TruncatedInputException("Box header at " + start + " is cut off by the end of input");
                }
                if (rest < 7)
                    throw new TruncatedInputException("Box header at " + start + " is cut off by the end of input");
                box = new IsoBox(_reader, -1, start, header);
            }
        } catch (TruncatedInputException e) {
            throw e;
        } catch (EOFException e) {
            if (_reader.getPosition() == start) {
                if (_end == -1)
                    return null;
                if (_container != null)
                    throw truncated(_container);
            }
            throw new TruncatedInputException("Box header at " + start + " is cut off by the end of input");
        }
        if (box.payloadSize < 0 && box.size != -1)
            throw new IOException("Box payload size is negative for type: " + box.type);
        long position = _reader.getPosition();
        long payloadSize = box.payloadSize;
        if (payloadSize != -1 && (payloadSize > Long.MAX_VALUE - position
            || (_end != -1 && payloadSize > _end - position)))
            throw new IOException("Box extends beyond its container: " + box.type);
        _done = false;
        _box = box;
        _payloadEnd = payloadSize == -1 ? -1 : position + payloadSize;
        return box;
    }

    private boolean endsWithQuickTimeTerminator(long start) throws IOException
    {
        return _end - start == 4 && _reader.getUInt32() == 0;
    }

    /**
     * A reader over the current box's payload, from wherever reading has got to. Its positions
     * start at 0 at the beginning of the payload; {@link IsoBox#payloadOffset} says where that
     * is in the input. Reads past the payload fail; a payload that extends to the end of input
     * has no limit.
     * <p>
     * A payload of up to 16 KiB is read in one piece on the first read, so reading its fields
     * costs no further calls on the input. Larger payloads are read as asked.
     */
    @NotNull
    public SequentialReader payload()
    {
        IsoBox box = current();
        if (_payload == null)
            _payload = new BoundedSequentialReader(_reader, box.payloadOffset, _payloadEnd, box);
        return _payload;
    }

    /** The payload reader to hand to a box reader: the in-memory payload itself once it was read in one piece. */
    @NotNull
    SequentialReader directPayload() throws IOException
    {
        payload();
        return _payload.direct();
    }

    /**
     * Reads the rest of the current box's payload. The array grows as data arrives, so a
     * declared size larger than the input fails at end of input rather than being allocated.
     *
     * @throws IOException if the payload is larger than {@code Integer.MAX_VALUE} or, when it
     *                     extends to the end of input, larger than 16 MiB
     */
    @NotNull
    public byte[] payloadBytes() throws IOException
    {
        return payloadBytes(Long.MAX_VALUE);
    }

    /** As {@link #payloadBytes()}, failing when more than {@code maxBytes} are left of the payload. */
    @NotNull
    byte[] payloadBytes(long maxBytes) throws IOException
    {
        IsoBox box = current();
        payload();
        BoundedSequentialReader payload = _payload;
        if (_payloadEnd == -1) {
            if (maxBytes >= MAX_EOF_PAYLOAD_SIZE)
                return readToEnd(payload, MAX_EOF_PAYLOAD_SIZE, "EOF-terminated box payload exceeds the 16 MiB limit");
            return readToEnd(payload, maxBytes, "payload is larger than the " + maxBytes + " bytes that may be read into memory");
        }
        if (box.payloadSize - payload.getPosition() > maxBytes)
            throw new IOException("payload of " + (box.payloadSize - payload.getPosition()) + " bytes is larger than the "
                + maxBytes + " bytes that may be read into memory");
        byte[] untouched = payload.takeUntouched();
        if (untouched != null)
            return untouched;
        long remaining = box.payloadSize - payload.getPosition();
        if (remaining > Integer.MAX_VALUE)
            throw new IOException("Box payload too large to read into memory: " + box.type);
        return payload.getBytes((int) remaining);
    }

    /**
     * As {@link #payloadBytes}, for a box of known size, but a payload that the input ends inside
     * of gives the bytes there are: the array is then shorter than the payload.
     */
    @NotNull
    byte[] payloadBytesAvailable() throws IOException
    {
        IsoBox box = current();
        payload();
        BoundedSequentialReader payload = _payload;
        byte[] untouched = payload.takeUntouched();
        if (untouched != null)
            return untouched;
        long remaining = box.payloadSize - payload.getPosition();
        if (remaining > Integer.MAX_VALUE)
            throw new IOException("Box payload too large to read into memory: " + box.type);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        while (remaining > 0) {
            int read = payload.getBytesUpTo(chunk, 0, (int) Math.min(chunk.length, remaining));
            if (read == 0) {
                try {
                    bytes.write(payload.getByte());
                    remaining--;
                } catch (EOFException e) {
                    break;
                }
            } else {
                bytes.write(chunk, 0, read);
                remaining -= read;
            }
        }
        return bytes.toByteArray();
    }

    /**
     * Iterates the boxes inside the current box's payload, from wherever reading has got to.
     *
     * @throws IOException if that would nest deeper than {@link #MAX_DEPTH}
     */
    @NotNull
    public IsoBoxIterator children() throws IOException
    {
        IsoBox box = current();
        if (_depth >= MAX_DEPTH)
            throw new IOException("Maximum box nesting depth exceeded");
        SequentialReader buffer = _payload == null ? null : _payload.inputView();
        return new IsoBoxIterator(buffer != null ? buffer : _reader, _payloadEnd, _depth + 1, box);
    }

    /** Starts with the box whose 8 header bytes, {@code header}, were the last bytes read. */
    @NotNull
    IsoBoxIterator startingWith(@NotNull byte[] header)
    {
        _firstHeader = header;
        return this;
    }

    /** The error for a payload that the input ends inside of. */
    @NotNull
    static EOFException truncated(@NotNull IsoBox box)
    {
        return new TruncatedInputException("Box '" + box.type + "' declares " + box.payloadSize
            + " bytes of payload, but the input ends before that");
    }

    /**
     * Skips {@code n} bytes and reads the last of them, because some streams (such as
     * {@code FileInputStream}) report skips past the end of input as successful.
     */
    static boolean skipVerified(@NotNull SequentialReader reader, long n) throws IOException
    {
        if (n <= 0)
            return true;
        if (!reader.trySkip(n - 1))
            return false;
        try {
            reader.getByte();
            return true;
        } catch (EOFException e) {
            return false;
        }
    }

    @NotNull
    private IsoBox current()
    {
        if (_box == null)
            throw new IllegalStateException("No current box; call next() first");
        return _box;
    }

    static final class PayloadLimitExceededException extends IOException
    {
        PayloadLimitExceededException(@NotNull String message)
        {
            super(message);
        }
    }

    @NotNull
    static byte[] readToEnd(@NotNull SequentialReader reader, long maxBytes, @NotNull String limitMessage) throws IOException
    {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        long total = 0;
        while (true) {
            int toRead = (int) Math.min(chunk.length, maxBytes - total);
            if (toRead == 0) {
                if (reader.getBytesUpTo(chunk, 0, 1) > 0)
                    throw new PayloadLimitExceededException(limitMessage);
                return payload.toByteArray();
            }
            int read = reader.getBytesUpTo(chunk, 0, toRead);
            if (read == 0) {
                try {
                    payload.write(reader.getByte());
                    total++;
                } catch (TruncatedInputException e) {
                    throw e;
                } catch (EOFException e) {
                    return payload.toByteArray();
                }
            } else {
                payload.write(chunk, 0, read);
                total += read;
            }
        }
    }
}
