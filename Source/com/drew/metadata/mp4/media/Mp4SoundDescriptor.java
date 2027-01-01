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

import com.drew.metadata.TagDescriptor;

public class Mp4SoundDescriptor extends TagDescriptor<Mp4SoundDirectory>
{
    public Mp4SoundDescriptor(Mp4SoundDirectory directory)
    {
        super(directory);
    }

    @Override
    public String getDescription(int tagType)
    {
        switch (tagType) {
            case Mp4SoundDirectory.TAG_AUDIO_FORMAT_RAW:
            case Mp4MediaDirectory.TAG_PROTECTION_SCHEME:
                return Mp4MediaDirectory.describeCode(_directory.getString(tagType));
            default:
                return super.getDescription(tagType);
        }
    }
}
