/*
 * Copyright 2002-2026 Drew Noakes and contributors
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
package com.drew.metadata.mov.metadata;

import com.drew.lang.annotations.NotNull;
import com.drew.metadata.mov.QuickTimeDirectory;

import java.util.HashMap;

/**
 * The still image of an Apple Live Photo's movie: the moment of the movie the photo was taken
 * at, from the timed metadata track whose key is {@code com.apple.quicktime.still-image-time}.
 */
public class QuickTimeLivePhotoDirectory extends QuickTimeDirectory
{
    /** The time of the still image in the movie, in seconds, as a rational. */
    public static final int TAG_STILL_IMAGE_TIME = 1;

    @NotNull
    private static final HashMap<Integer, String> _tagNameMap = new HashMap<Integer, String>();

    static
    {
        _tagNameMap.put(TAG_STILL_IMAGE_TIME, "Still Image Time");
    }

    public QuickTimeLivePhotoDirectory()
    {
        this.setDescriptor(new QuickTimeLivePhotoDescriptor(this));
    }

    @Override
    @NotNull
    public String getName()
    {
        return "QuickTime Live Photo";
    }

    @Override
    @NotNull
    protected HashMap<Integer, String> getTagNameMap()
    {
        return _tagNameMap;
    }
}
