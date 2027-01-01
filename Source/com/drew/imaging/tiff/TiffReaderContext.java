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

import com.drew.lang.annotations.NotNull;

import java.util.HashSet;
import java.util.Set;

/**
 * State shared by one walk of TIFF data by {@link TiffReader}, including the nested IFDs that handlers
 * process, such as makernotes.
 * <p>
 * {@link TiffReader#processTiff} creates one context per walk. Pass the same instance to nested
 * {@link TiffReader#processIfd} calls so the whole walk shares its state.
 */
public final class TiffReaderContext
{
    @NotNull
    private final Set<Integer> _visitedIfdOffsets;

    public TiffReaderContext()
    {
        _visitedIfdOffsets = new HashSet<Integer>();
    }

    /**
     * Creates a context that shares {@code visitedIfdOffsets}, supporting callers of the deprecated
     * {@code Set<Integer>} overloads of {@link TiffReader#processIfd} and {@link TiffHandler#customProcessTag}.
     *
     * @param visitedIfdOffsets the IFD offsets already visited, which this context updates
     * @deprecated Use {@link #TiffReaderContext()} and pass the context through the walk instead.
     */
    @Deprecated
    public TiffReaderContext(@NotNull Set<Integer> visitedIfdOffsets)
    {
        _visitedIfdOffsets = visitedIfdOffsets;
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

    /** Supports the deprecated {@code Set<Integer>} overloads, which share this context's visited offsets. */
    @NotNull
    Set<Integer> getVisitedIfdOffsets()
    {
        return _visitedIfdOffsets;
    }
}
