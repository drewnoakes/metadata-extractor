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
package com.drew.metadata.mp4.media;

import com.drew.lang.annotations.NotNull;

import java.util.HashMap;

public class Mp4SoundDirectory extends Mp4MediaDirectory
{
    // Sound Sample Description Atom
    public static final int TAG_AUDIO_FORMAT                            = 301;
    public static final int TAG_NUMBER_OF_CHANNELS                      = 302;
    public static final int TAG_AUDIO_SAMPLE_SIZE                       = 303;
    public static final int TAG_AUDIO_SAMPLE_RATE                       = 304;

    public static final int TAG_SOUND_BALANCE                           = 305;
    public static final int TAG_AUDIO_FORMAT_RAW                        = 306;
    /** Bits per second from the sample entry's {@code esds} decoder configuration. */
    public static final int TAG_MAX_BITRATE                             = 307;
    public static final int TAG_AVERAGE_BITRATE                         = 308;

    public Mp4SoundDirectory()
    {
        this.setDescriptor(new Mp4SoundDescriptor(this));
    }

    @NotNull
    private static final HashMap<Integer, String> _tagNameMap = new HashMap<Integer, String>();

    static
    {
        Mp4MediaDirectory.addMp4MediaTags(_tagNameMap);
        _tagNameMap.put(TAG_AUDIO_FORMAT, "Format");
        _tagNameMap.put(TAG_AUDIO_FORMAT_RAW, "Format (Raw)");
        _tagNameMap.put(TAG_NUMBER_OF_CHANNELS, "Number of Channels");
        _tagNameMap.put(TAG_AUDIO_SAMPLE_SIZE, "Sample Size");
        _tagNameMap.put(TAG_AUDIO_SAMPLE_RATE, "Sample Rate");
        _tagNameMap.put(TAG_SOUND_BALANCE, "Balance");
        _tagNameMap.put(TAG_MAX_BITRATE, "Max Bitrate");
        _tagNameMap.put(TAG_AVERAGE_BITRATE, "Average Bitrate");
    }

    @Override
    @NotNull
    public String getName()
    {
        return "MP4 Sound";
    }

    @Override
    @NotNull
    protected HashMap<Integer, String> getTagNameMap()
    {
        return _tagNameMap;
    }
}
