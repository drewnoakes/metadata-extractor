/*
 * Copyright 2002-2020 Drew Noakes and contributors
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
package com.drew.metadata.heif;

/**
 * @author Arthur Normand
 *
 * Describes the types of items that can be found in the "mdat" HEIF container.
 *
 * @deprecated the HEIF reader no longer uses these constants; its item readers in
 * {@link com.drew.imaging.heif.HeifMetadataReader} accept items by type. To be removed in a future
 * major version.
 */
@Deprecated
public class HeifItemTypes
{
    public static final String ITEM_EXIF                        = "Exif";
    public static final String ITEM_MIME                        = "mime";
}
