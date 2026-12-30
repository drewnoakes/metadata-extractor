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

import com.drew.lang.RandomAccessFileReader;
import com.drew.lang.RandomAccessReader;
import com.drew.lang.RandomAccessStreamReader;
import com.drew.lang.annotations.NotNull;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.Tag;
import com.drew.metadata.exif.ExifDirectoryBase;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifImageDirectory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.ExifThumbnailDirectory;
import com.drew.metadata.exif.ExifTiffHandler;
import com.drew.metadata.file.FileSystemMetadataReader;

import java.io.*;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Obtains all available metadata from TIFF formatted files.  Note that TIFF files include many digital camera RAW
 * formats, including Canon (CRW, CR2), Nikon (NEF), Olympus (ORF) and Panasonic (RW2).
 *
 * @author Darren Salomons
 * @author Drew Noakes https://drewnoakes.com
 */
public class TiffMetadataReader
{
    /**
     * Limits how many follower IFDs are kept as separate directories before their own tags are known.
     * Empty follower IFDs are only six bytes, so each one would otherwise create a directory. Beyond this
     * limit, followers are handled as they were before pages without PageNumber were preserved.
     */
    static final int MAX_SEPARATE_FOLLOWER_IFDS = 4096;

    @NotNull
    public static Metadata readMetadata(@NotNull File file) throws IOException, TiffProcessingException
    {
        RandomAccessFile randomAccessFile = new RandomAccessFile(file, "r");
        Metadata metadata;
        try {
            metadata = readMetadata(new RandomAccessFileReader(randomAccessFile));
        } finally {
            randomAccessFile.close();
        }
        new FileSystemMetadataReader().read(file, metadata);
        return metadata;
    }

    @NotNull
    public static Metadata readMetadata(@NotNull InputStream inputStream) throws IOException, TiffProcessingException
    {
        // TIFF processing requires random access, as directories can be scattered throughout the byte sequence.
        // InputStream does not support seeking backwards, so we wrap it with RandomAccessStreamReader, which
        // buffers data from the stream as we seek forward.

        return readMetadata(new RandomAccessStreamReader(inputStream));
    }

    @NotNull
    public static Metadata readMetadata(@NotNull RandomAccessReader reader) throws IOException, TiffProcessingException
    {
        Metadata metadata = new Metadata();
        ExifTiffHandler handler = new ExifTiffHandler(metadata, null, 0)
        {
            private int _separateFollowerCount;

            @Override
            public boolean hasFollowerIfd()
            {
                // The next IFD's own tags determine whether it is a page. Keep it
                // separate until those tags have been read, even without PageNumber.
                if (_currentDirectory instanceof ExifImageDirectory
                    || (_currentDirectory instanceof ExifIFD0Directory && !isCameraImage(_currentDirectory, _metadata))) {
                    // Numbered pages are always kept separate, as before.
                    if (_currentDirectory.containsTag(ExifDirectoryBase.TAG_PAGE_NUMBER))
                        return super.hasFollowerIfd();
                    if (_separateFollowerCount < MAX_SEPARATE_FOLLOWER_IFDS) {
                        _separateFollowerCount++;
                        pushDirectory(ExifImageDirectory.class);
                        return true;
                    }
                    if (_separateFollowerCount++ == MAX_SEPARATE_FOLLOWER_IFDS)
                        error("More than " + MAX_SEPARATE_FOLLOWER_IFDS + " follower IFDs; later IFDs without PageNumber may be merged");
                }
                return super.hasFollowerIfd();
            }
        };
        new TiffReader().processTiff(reader, handler, 0);
        return classifyFollowers(metadata);
    }

    private static boolean isCameraImage(@NotNull Directory first, @NotNull Metadata metadata)
    {
        // RAW streams without a filename may be detected as ordinary TIFF.
        final int dngVersion = 0xC612;
        if (first.containsTag(dngVersion) || first.containsTag(ExifDirectoryBase.TAG_CFA_PATTERN_2))
            return true;

        // A TIFF page can retain the original camera's make and exposure time.
        if (isPage(first, false))
            return false;

        if (!first.containsTag(ExifDirectoryBase.TAG_MAKE))
            return false;

        // Image SubIFDs and the Exif SubIFD share a directory type, and image SubIFDs
        // (tag 0x014A) are visited before the Exif pointer (tag 0x8769).
        for (ExifSubIFDDirectory exif : metadata.getDirectoriesOfType(ExifSubIFDDirectory.class)) {
            if (exif.getParent() == first && exif.containsTag(ExifDirectoryBase.TAG_EXPOSURE_TIME))
                return true;
        }
        return false;
    }

    private static boolean isPage(@NotNull Directory directory, boolean inferFromLayout)
    {
        Integer type = directory.getInteger(ExifDirectoryBase.TAG_NEW_SUBFILE_TYPE);
        Integer oldType = directory.getInteger(ExifDirectoryBase.TAG_SUBFILE_TYPE);
        // Reduced images and transparency masks are not full pages, even when the page bit is set.
        if ((type != null && (type & 0x5) != 0) || (oldType != null && oldType == 2))
            return false;

        Directory parent = directory.getParent();
        if (directory.containsTag(ExifDirectoryBase.TAG_PAGE_NUMBER)
            || (parent != null && parent.containsTag(ExifDirectoryBase.TAG_PAGE_NUMBER))
            || (type != null && (type & 2) != 0) || (oldType != null && oldType == 3))
            return true;

        // JPEGInterchangeFormat and its length can also describe a full TIFF page.
        // Treat them as thumbnail hints only when there is no page information.
        if (directory.containsTag(ExifThumbnailDirectory.TAG_THUMBNAIL_OFFSET)
            || directory.containsTag(ExifThumbnailDirectory.TAG_THUMBNAIL_LENGTH))
            return false;

        return inferFromLayout && directory.containsTag(ExifDirectoryBase.TAG_IMAGE_WIDTH)
            && directory.containsTag(ExifDirectoryBase.TAG_IMAGE_HEIGHT)
            && (directory.containsTag(ExifDirectoryBase.TAG_STRIP_OFFSETS) || directory.containsTag(ExifDirectoryBase.TAG_TILE_OFFSETS));
    }

    @NotNull
    private static Metadata classifyFollowers(@NotNull Metadata metadata)
    {
        Map<Directory, Directory> thumbnails = new IdentityHashMap<Directory, Directory>();
        for (Directory directory : metadata.getDirectories()) {
            if (directory instanceof ExifImageDirectory && !isPage(directory, true)) {
                ExifThumbnailDirectory thumbnail = new ExifThumbnailDirectory(0);
                if (directory.getParent() != null)
                    thumbnail.setParent(directory.getParent());
                for (Tag tag : directory.getTags())
                    thumbnail.setObject(tag.getTagType(), directory.getObject(tag.getTagType()));
                for (String error : directory.getErrors())
                    thumbnail.addError(error);
                thumbnails.put(directory, thumbnail);
            }
        }
        if (thumbnails.isEmpty())
            return metadata;

        // Keep the original traversal order and parent references, including sub-IFDs.
        Metadata result = new Metadata();
        for (Directory directory : metadata.getDirectories()) {
            Directory thumbnail = thumbnails.get(directory);
            if (thumbnail != null)
                directory = thumbnail;
            Directory parent = thumbnails.get(directory.getParent());
            if (parent != null)
                directory.setParent(parent);
            result.addDirectory(directory);
        }
        return result;
    }
}
