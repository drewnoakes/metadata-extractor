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
import com.drew.lang.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** What the walks of one file share, as opposed to what belongs to a single box. */
final class WalkState
{
    /** The readers of the walk in progress. */
    @Nullable
    IsoBoxReaders readers;
    /** Whether a reader ended the walk. */
    boolean stopped;
    /** The ranges asked for and not served yet. */
    @NotNull
    final Ranges ranges = new Ranges();
    /** Whether the walk can read ranges by position at the end. */
    boolean seekable;
    /** How many of the walk's locating boxes (see {@link IsoBoxReader#getLocatingPaths}) have not been read yet. */
    int locatingLeft;
    /** Which of the walk's locating boxes have been read, by index. */
    @Nullable
    boolean[] locatingSeen;
    /** The boxes kept for ranges while a locating box is still to come. */
    @Nullable
    private List<IsoBoxContext.Retained> _retained;
    /** How many payload bytes the kept boxes hold. */
    long retainedBytes;

    /** Keeps {@code kept} for the rest of the walk. */
    void retain(@NotNull IsoBoxContext.Retained kept)
    {
        if (_retained == null)
            _retained = new ArrayList<IsoBoxContext.Retained>(1);
        _retained.add(kept);
    }

    /** The kept box holding all of the range, if any. */
    @Nullable
    IsoBoxContext.Retained retained(long offset, long length)
    {
        if (_retained == null)
            return null;
        for (IsoBoxContext.Retained kept : _retained) {
            if (kept.covers(offset, length))
                return kept;
        }
        return null;
    }

    /** Forgets the kept boxes. */
    void releaseRetained()
    {
        _retained = null;
        retainedBytes = 0;
    }
}
