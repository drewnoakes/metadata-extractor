/*
 * Copyright 2002-2025 Drew Noakes and contributors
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
package com.drew.metadata.mp4.media;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class Mp4HintDirectoryTest
{
    @Test
    public void testHintTagsKeepTheMediaTagsEveryTrackHas()
    {
        Mp4HintDirectory directory = new Mp4HintDirectory();
        directory.setLong(Mp4MediaDirectory.TAG_CREATION_TIME, 1);
        directory.setLong(Mp4MediaDirectory.TAG_DURATION, 2);
        directory.setLong(Mp4HintDirectory.TAG_MAX_PDU_SIZE, 3);
        directory.setLong(Mp4HintDirectory.TAG_MAX_BITRATE, 4);

        assertEquals(1L, directory.getObject(Mp4MediaDirectory.TAG_CREATION_TIME));
        assertEquals(2L, directory.getObject(Mp4MediaDirectory.TAG_DURATION));
        assertEquals("Creation Time", directory.getTagName(Mp4MediaDirectory.TAG_CREATION_TIME));
        assertEquals("Duration", directory.getTagName(Mp4MediaDirectory.TAG_DURATION));
        assertEquals("Max PDU Size", directory.getTagName(Mp4HintDirectory.TAG_MAX_PDU_SIZE));
        assertEquals("Max Bitrate", directory.getTagName(Mp4HintDirectory.TAG_MAX_BITRATE));
    }
}
