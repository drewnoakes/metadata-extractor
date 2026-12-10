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
package com.drew.imaging.isobmff;

import com.drew.lang.SequentialReader;
import com.drew.lang.annotations.NotNull;

import java.io.IOException;

/**
 * A view of another reader that shifts {@link #getPosition()} by a fixed offset while sharing
 * its cursor. Used to iterate child boxes inside an in-memory payload with input offsets.
 */
final class OffsetSequentialReader extends SequentialReader
{
    @NotNull
    private final SequentialReader _delegate;
    private final long _offset;

    OffsetSequentialReader(@NotNull SequentialReader delegate, long offset)
    {
        _delegate = delegate;
        _offset = offset;
    }

    @Override
    public long getPosition() throws IOException
    {
        return _offset + _delegate.getPosition();
    }

    @Override
    public byte getByte() throws IOException
    {
        return _delegate.getByte();
    }

    @Override
    @NotNull
    public byte[] getBytes(int count) throws IOException
    {
        return _delegate.getBytes(count);
    }

    @Override
    public void getBytes(@NotNull byte[] buffer, int offset, int count) throws IOException
    {
        _delegate.getBytes(buffer, offset, count);
    }

    @Override
    public int getBytesUpTo(@NotNull byte[] buffer, int offset, int count) throws IOException
    {
        return _delegate.getBytesUpTo(buffer, offset, count);
    }

    @Override
    public void skip(long n) throws IOException
    {
        _delegate.skip(n);
    }

    @Override
    public boolean trySkip(long n) throws IOException
    {
        return _delegate.trySkip(n);
    }

    @Override
    @NotNull
    public byte[] getNullTerminatedBytes(int maxLengthBytes, boolean moveToMaxLength) throws IOException
    {
        return _delegate.getNullTerminatedBytes(maxLengthBytes, moveToMaxLength);
    }

    @Override
    public int available()
    {
        return _delegate.available();
    }
}
