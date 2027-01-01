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
package com.drew.imaging.tiff;

import com.drew.imaging.FileType;
import com.drew.imaging.ImageMetadataReader;
import com.drew.lang.ByteArrayReader;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.Tag;
import com.drew.metadata.exif.ExifDirectoryBase;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifImageDirectory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.ExifThumbnailDirectory;
import com.drew.metadata.exif.ExifTiffHandler;
import com.drew.metadata.file.FileTypeDirectory;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;

import static org.junit.Assert.*;

public class TiffTraversalTest
{
    @Test
    public void testLongFollowerChain() throws Exception
    {
        assertLongFollowerChain(false);
    }

    @Test
    public void testLongBigTiffFollowerChain() throws Exception
    {
        assertLongFollowerChain(true);
    }

    private static void assertLongFollowerChain(boolean bigTiff) throws Exception
    {
        int count = 65568;
        ByteBuffer data = createTiff((bigTiff ? 16 : 8) + (bigTiff ? 56 : 30) * count, bigTiff);
        for (int i = 0; i < count; i++) {
            if (bigTiff)
                data.putLong(2);
            else
                data.putShort((short)2);
            putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, i + 1, bigTiff);
            putTag(data, ExifDirectoryBase.TAG_PAGE_NUMBER, i, bigTiff);
            if (bigTiff)
                data.putLong(i == count - 1 ? 0 : data.position() + 8);
            else
                data.putInt(i == count - 1 ? 0 : data.position() + 4);
        }

        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(data.array()));
        assertFalse(metadata.hasErrors());
        assertEquals(count - 1, metadata.getDirectoriesOfType(ExifImageDirectory.class).size());
        int width = 1;
        for (Directory directory : metadata.getDirectories()) {
            if (directory instanceof ExifIFD0Directory || directory instanceof ExifImageDirectory)
                assertEquals(width++, directory.getInt(ExifDirectoryBase.TAG_IMAGE_WIDTH));
        }
        assertEquals(count + 1, width);
    }

    @Test
    public void testPagesWithoutPageNumbers() throws Exception
    {
        // The three pages in #648 have different sizes, JPEG-compressed strips and no PageNumber.
        ByteBuffer data = createTiff(8 + 3 * 54);
        int[][] sizes = { { 432, 585 }, { 432, 1170 }, { 864, 585 } };
        for (int i = 0; i < sizes.length; i++) {
            data.putShort((short)4);
            putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, sizes[i][0]);
            putTag(data, ExifDirectoryBase.TAG_IMAGE_HEIGHT, sizes[i][1]);
            data.putShort((short)ExifDirectoryBase.TAG_COMPRESSION).putShort((short)3).putInt(1);
            data.putShort((short)7).putShort((short)0);
            putTag(data, ExifDirectoryBase.TAG_STRIP_OFFSETS, i + 1);
            data.putInt(i == sizes.length - 1 ? 0 : data.position() + 4);
        }

        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(data.array()));
        assertFalse(metadata.hasErrors());
        assertEquals(2, metadata.getDirectoriesOfType(ExifImageDirectory.class).size());
        assertFalse(metadata.containsDirectoryOfType(ExifThumbnailDirectory.class));
        Directory parent = null;
        int i = 0;
        for (Directory directory : metadata.getDirectories()) {
            if (directory instanceof FileTypeDirectory)
                continue;
            assertEquals(i == 0 ? ExifIFD0Directory.class : ExifImageDirectory.class, directory.getClass());
            assertSame(parent, directory.getParent());
            assertEquals(sizes[i][0], directory.getInt(ExifDirectoryBase.TAG_IMAGE_WIDTH));
            assertEquals(sizes[i][1], directory.getInt(ExifDirectoryBase.TAG_IMAGE_HEIGHT));
            assertEquals(i + 1, directory.getInt(ExifDirectoryBase.TAG_STRIP_OFFSETS));
            i++;
            parent = directory;
        }
        assertEquals(3, i);
    }

    @Test
    public void testFollowerSubfileType() throws Exception
    {
        for (int type : new int[] { 0, 1, 2, 3, 4 }) {
            Metadata metadata = TiffMetadataReader.readMetadata(new ByteArrayReader(createImagePair(type).array()));
            assertFalse(metadata.hasErrors());
            assertEquals(2, metadata.getDirectoryCount());
            Class<? extends Directory> expected = type == 0 || type == 2 ? ExifImageDirectory.class : ExifThumbnailDirectory.class;
            Directory follower = metadata.getFirstDirectoryOfType(expected);
            assertNotNull("NewSubfileType " + type, follower);
            assertSame(metadata.getFirstDirectoryOfType(ExifIFD0Directory.class), follower.getParent());
            assertEquals(type, follower.getInt(ExifDirectoryBase.TAG_NEW_SUBFILE_TYPE));
        }
    }

    @Test
    public void testPageFlagWithCameraMetadata() throws Exception
    {
        int exifOffset = 8 + 66 + 2 * 42;
        ByteBuffer data = createTiff(exifOffset + 18 + 8);
        for (int i = 0; i < 3; i++) {
            data.putShort((short)(i == 0 ? 5 : 3));
            putTag(data, ExifDirectoryBase.TAG_NEW_SUBFILE_TYPE, 2);
            putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, 32 + 16 * i);
            putTag(data, ExifDirectoryBase.TAG_IMAGE_HEIGHT, 16 + 8 * i);
            if (i == 0) {
                data.putShort((short)ExifDirectoryBase.TAG_MAKE).putShort((short)2).putInt(4);
                data.put(new byte[] { 'L', 'a', 'b', 0 });
                putTag(data, ExifIFD0Directory.TAG_EXIF_SUB_IFD_OFFSET, exifOffset);
            }
            data.putInt(i == 2 ? 0 : data.position() + 4);
        }
        data.putShort((short)1);
        data.putShort((short)ExifDirectoryBase.TAG_EXPOSURE_TIME).putShort((short)5).putInt(1).putInt(exifOffset + 18);
        data.putInt(0).putInt(1).putInt(125);

        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(data.array()));
        assertFalse(metadata.hasErrors());
        assertEquals(2, metadata.getDirectoriesOfType(ExifImageDirectory.class).size());
        assertEquals(48, metadata.getFirstDirectoryOfType(ExifImageDirectory.class).getInt(ExifDirectoryBase.TAG_IMAGE_WIDTH));
    }

    @Test
    public void testJpegInterchangePage() throws Exception
    {
        // The JDK TIFF writer can store a numbered page as a single JPEG stream.
        for (int type : new int[] { 2, 3, 6 }) {
            ByteBuffer data = createTiff(8 + 2 * 66);
            for (int page = 0; page < 2; page++) {
                data.putShort((short)5);
                putTag(data, ExifDirectoryBase.TAG_NEW_SUBFILE_TYPE, page == 0 ? 2 : type);
                data.putShort((short)ExifDirectoryBase.TAG_COMPRESSION).putShort((short)3).putInt(1).putInt(6);
                data.putShort((short)ExifDirectoryBase.TAG_PAGE_NUMBER).putShort((short)3).putInt(2);
                data.putShort((short)page).putShort((short)2);
                putTag(data, ExifThumbnailDirectory.TAG_THUMBNAIL_OFFSET, 140 + page * 16);
                putTag(data, ExifThumbnailDirectory.TAG_THUMBNAIL_LENGTH, 16);
                data.putInt(page == 0 ? data.position() + 4 : 0);
            }

            Metadata metadata = TiffMetadataReader.readMetadata(new ByteArrayReader(data.array()));
            assertFalse(metadata.hasErrors());
            Class<? extends Directory> expected = type == 2 ? ExifImageDirectory.class : ExifThumbnailDirectory.class;
            Directory follower = metadata.getFirstDirectoryOfType(expected);
            assertNotNull("NewSubfileType " + type, follower);
            assertArrayEquals(new int[] { 1, 2 }, follower.getIntArray(ExifDirectoryBase.TAG_PAGE_NUMBER));
            assertEquals(156, follower.getInt(ExifThumbnailDirectory.TAG_THUMBNAIL_OFFSET));
        }
    }

    @Test
    public void testEmbeddedExifAndRawKeepThumbnail() throws Exception
    {
        ByteBuffer data = createImagePair(0);
        Metadata exif = readTiff(data);
        Metadata raw = ImageMetadataReader.readMetadata(new ByteArrayInputStream(data.array()), data.capacity(), FileType.Nef);
        for (Metadata metadata : Arrays.asList(exif, raw)) {
            assertFalse(metadata.hasErrors());
            assertFalse(metadata.containsDirectoryOfType(ExifImageDirectory.class));
            ExifThumbnailDirectory thumbnail = metadata.getFirstDirectoryOfType(ExifThumbnailDirectory.class);
            assertNotNull(thumbnail);
            assertSame(metadata.getFirstDirectoryOfType(ExifIFD0Directory.class), thumbnail.getParent());
            assertEquals(100, thumbnail.getInt(ExifDirectoryBase.TAG_IMAGE_WIDTH));
        }
    }

    @Test
    public void testSeparateFollowerIfdsAreBounded() throws Exception
    {
        // Empty IFDs are six bytes each. Beyond the limit, followers merge as before.
        int count = TiffMetadataReader.MAX_SEPARATE_FOLLOWER_IFDS + 100;
        ByteBuffer data = createTiff(8 + 18 + count * 6);
        data.putShort((short)1);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, 1);
        for (int i = 0; i < count; i++)
            data.putInt(data.position() + 4).putShort((short)0);
        data.putInt(0);

        Metadata metadata = TiffMetadataReader.readMetadata(new ByteArrayReader(data.array()));
        assertEquals(TiffMetadataReader.MAX_SEPARATE_FOLLOWER_IFDS + 2, metadata.getDirectoryCount());
        assertTrue(metadata.hasErrors());
    }

    @Test
    public void testCameraExifAfterImageSubIfd() throws Exception
    {
        // SubIFDs (0x014A) precede the Exif pointer (0x8769), so both become ExifSubIFDDirectory
        // children of IFD0 and the image SubIFD is visited first.
        ByteBuffer data = createTiff(160);
        data.putShort((short)3);
        data.putShort((short)ExifDirectoryBase.TAG_MAKE).putShort((short)2).putInt(4);
        data.put(new byte[] { 'C', 'a', 'm', 0 });
        putTag(data, ExifDirectoryBase.TAG_SUB_IFD_OFFSET, 50);
        putTag(data, ExifIFD0Directory.TAG_EXIF_SUB_IFD_OFFSET, 92);
        data.putInt(118);

        data.putShort((short)3);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, 4000);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_HEIGHT, 3000);
        putTag(data, ExifDirectoryBase.TAG_STRIP_OFFSETS, 1);
        data.putInt(0);

        data.putShort((short)1);
        data.putShort((short)ExifDirectoryBase.TAG_EXPOSURE_TIME).putShort((short)5).putInt(1).putInt(110);
        data.putInt(0).putInt(1).putInt(125);

        data.putShort((short)3);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, 160);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_HEIGHT, 120);
        putTag(data, ExifDirectoryBase.TAG_STRIP_OFFSETS, 2);
        data.putInt(0);

        Metadata metadata = TiffMetadataReader.readMetadata(new ByteArrayReader(data.array()));
        assertFalse(metadata.hasErrors());
        assertEquals(2, metadata.getDirectoriesOfType(ExifSubIFDDirectory.class).size());
        assertFalse(metadata.containsDirectoryOfType(ExifImageDirectory.class));
        ExifThumbnailDirectory thumbnail = metadata.getFirstDirectoryOfType(ExifThumbnailDirectory.class);
        assertNotNull(thumbnail);
        assertSame(metadata.getFirstDirectoryOfType(ExifIFD0Directory.class), thumbnail.getParent());
        assertEquals(160, thumbnail.getInt(ExifDirectoryBase.TAG_IMAGE_WIDTH));
    }

    private static ByteBuffer createImagePair(int subfileType)
    {
        ByteBuffer data = createTiff(8 + 42 + 54);
        data.putShort((short)3);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, 200);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_HEIGHT, 300);
        putTag(data, ExifDirectoryBase.TAG_STRIP_OFFSETS, 1);
        data.putInt(data.position() + 4);
        data.putShort((short)4);
        putTag(data, ExifDirectoryBase.TAG_NEW_SUBFILE_TYPE, subfileType);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, 100);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_HEIGHT, 150);
        putTag(data, ExifDirectoryBase.TAG_STRIP_OFFSETS, 2);
        data.putInt(0);
        return data;
    }

    @Test
    public void testDeepSubIfdChain() throws Exception
    {
        assertDeepSubIfdChain(false, false);
    }

    @Test
    public void testDeepSubIfdChainInJpeg() throws Exception
    {
        assertDeepSubIfdChain(true, false);
    }

    @Test
    public void testDeepBigTiffSubIfdChain() throws Exception
    {
        assertDeepSubIfdChain(false, true);
    }

    private static void assertDeepSubIfdChain(boolean jpeg, boolean bigTiff) throws Exception
    {
        int count = 3600;
        ByteBuffer data = createTiff((bigTiff ? 16 : 8) + (bigTiff ? 36 : 18) * count, bigTiff);
        for (int i = 0; i < count; i++) {
            if (bigTiff)
                data.putLong(1);
            else
                data.putShort((short)1);
            putTag(data, i == count - 1 ? ExifDirectoryBase.TAG_IMAGE_HEIGHT : ExifDirectoryBase.TAG_SUB_IFD_OFFSET,
                i == count - 1 ? 123 : data.position() + (bigTiff ? 28 : 16), bigTiff);
            if (bigTiff)
                data.putLong(0);
            else
                data.putInt(0);
        }

        Metadata metadata;
        if (jpeg) {
            ByteBuffer image = ByteBuffer.allocate(data.capacity() + 14);
            image.putShort((short)0xFFD8).putShort((short)0xFFE1);
            image.putShort((short)(data.capacity() + 8));
            image.put(new byte[] { 'E', 'x', 'i', 'f', 0, 0 }).put(data.array());
            image.putShort((short)0xFFD9);
            metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(image.array()));
            assertEquals("image/jpeg", metadata.getFirstDirectoryOfType(FileTypeDirectory.class).getString(FileTypeDirectory.TAG_DETECTED_FILE_MIME_TYPE));
        } else {
            metadata = readTiff(data);
        }
        assertFalse(metadata.hasErrors());
        assertEquals(count - 1, metadata.getDirectoriesOfType(ExifSubIFDDirectory.class).size());
        Directory parent = null;
        int directoryCount = 0;
        for (Directory directory : metadata.getDirectories()) {
            if (!(directory instanceof ExifIFD0Directory) && !(directory instanceof ExifSubIFDDirectory))
                continue;
            assertSame(parent, directory.getParent());
            parent = directory;
            directoryCount++;
        }
        assertEquals(count, directoryCount);
        assertNotNull(parent);
        assertEquals(123, parent.getInt(ExifDirectoryBase.TAG_IMAGE_HEIGHT));
    }

    @Test
    public void testSubIfdArrayAndFollowerOrder() throws Exception
    {
        ByteBuffer data = createTiff(112);
        data.putShort((short)3);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, 1);
        data.putShort((short)ExifDirectoryBase.TAG_SUB_IFD_OFFSET).putShort((short)4).putInt(2).putInt(50);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_HEIGHT, 9);
        data.putInt(94);
        data.putInt(58).putInt(76);
        for (int i = 2; i <= 4; i++) {
            data.putShort((short)1);
            putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, i);
            data.putInt(0);
        }

        Metadata metadata = new Metadata();
        TrackingHandler handler = new TrackingHandler(metadata);
        new TiffReader().processTiff(new ByteArrayReader(data.array()), handler, 0);

        assertFalse(metadata.hasErrors());
        assertEquals(Arrays.asList(1L, 2L, 3L, 4L), handler.widths);
        assertEquals(Arrays.asList("Exif SubIFD", "Exif SubIFD", "Exif Thumbnail", "Exif IFD0"), handler.endings);
        assertEquals(4, metadata.getDirectoryCount());
        Directory root = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
        assertNotNull(root);
        assertEquals(9, root.getInt(ExifDirectoryBase.TAG_IMAGE_HEIGHT));
        for (Directory directory : metadata.getDirectories())
            if (directory != root)
                assertSame(root, directory.getParent());
        assertNull(handler.currentDirectory());
    }

    @Test
    public void testCyclicSubIfd() throws Exception
    {
        ByteBuffer data = createTiff(38);
        data.putShort((short)2);
        putTag(data, ExifDirectoryBase.TAG_SUB_IFD_OFFSET, 8);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, 123);
        data.putInt(0);

        Metadata metadata = new Metadata();
        TrackingHandler handler = new TrackingHandler(metadata);
        new TiffReader().processTiff(new ByteArrayReader(data.array()), handler, 0);

        assertFalse(metadata.hasErrors());
        assertEquals(2, metadata.getDirectoryCount());
        assertEquals(123, metadata.getFirstDirectoryOfType(ExifIFD0Directory.class).getInt(ExifDirectoryBase.TAG_IMAGE_WIDTH));
        assertEquals(Arrays.asList("Exif SubIFD", "Exif IFD0"), handler.endings);
        assertNull(handler.currentDirectory());
    }

    @Test
    public void testInvalidSubIfdRestoresParent() throws Exception
    {
        ByteBuffer data = createTiff(38);
        data.putShort((short)2);
        putTag(data, ExifDirectoryBase.TAG_SUB_IFD_OFFSET, 1000);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, 123);
        data.putInt(0);

        Metadata metadata = readTiff(data);
        assertTrue(metadata.hasErrors());
        assertEquals(123, metadata.getFirstDirectoryOfType(ExifIFD0Directory.class).getInt(ExifDirectoryBase.TAG_IMAGE_WIDTH));
        Directory child = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
        assertNotNull(child);
        assertEquals("Ignored IFD marked to start outside data segment", child.getErrors().iterator().next());
    }

    @Test
    public void testByteOrderRestoredAfterSubIfd() throws Exception
    {
        ByteBuffer data = createMixedByteOrderTiff();
        Metadata metadata = new Metadata();
        ByteArrayReader reader = new ByteArrayReader(data.array());
        TrackingHandler handler = new TrackingHandler(metadata);
        new TiffReader().processTiff(reader, handler, 0);

        assertFalse(metadata.hasErrors());
        assertFalse(reader.isMotorolaByteOrder());
        assertEquals(Arrays.asList(456L, 123L), handler.widths);
        assertEquals(Arrays.asList("Exif SubIFD", "Exif IFD0"), handler.endings);
        assertNull(handler.currentDirectory());
    }

    @Test
    public void testIOExceptionUnwindsIfdsAndByteOrder() throws Exception
    {
        ByteArrayReader reader = new ByteArrayReader(createMixedByteOrderTiff().array())
        {
            @Override
            public byte getByte(int index) throws IOException
            {
                if (index == 48)
                    throw new IOException("Read failed");
                return super.getByte(index);
            }
        };
        TrackingHandler handler = new TrackingHandler(new Metadata());
        try {
            new TiffReader().processTiff(reader, handler, 0);
            fail("Expected IOException");
        } catch (IOException e) {
            assertEquals("Read failed", e.getMessage());
        }
        assertFalse(reader.isMotorolaByteOrder());
        assertEquals(Arrays.asList("Exif SubIFD", "Exif IFD0"), handler.endings);
        assertNull(handler.currentDirectory());
    }

    private static ByteBuffer createMixedByteOrderTiff()
    {
        ByteBuffer data = createTiff(56);
        data.putShort((short)2);
        putTag(data, ExifDirectoryBase.TAG_SUB_IFD_OFFSET, 38);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, 123);
        data.putInt(0);
        data.order(ByteOrder.BIG_ENDIAN).putShort((short)1);
        putTag(data, ExifDirectoryBase.TAG_IMAGE_WIDTH, 456);
        data.putInt(0);
        return data;
    }

    private static class TrackingHandler extends ExifTiffHandler
    {
        final List<Long> widths = new ArrayList<Long>();
        final List<String> endings = new ArrayList<String>();

        TrackingHandler(Metadata metadata)
        {
            super(metadata, null, 0);
        }

        @Override
        public void setInt32u(int tagId, long value)
        {
            if (tagId == ExifDirectoryBase.TAG_IMAGE_WIDTH)
                widths.add(value);
            super.setInt32u(tagId, value);
        }

        @Override
        public void endingIFD()
        {
            endings.add(_currentDirectory.getName());
            super.endingIFD();
        }

        Directory currentDirectory()
        {
            return _currentDirectory;
        }
    }

    private static ByteBuffer createTiff(int size)
    {
        return createTiff(size, false);
    }

    private static ByteBuffer createTiff(int size, boolean bigTiff)
    {
        ByteBuffer data = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        data.put((byte)'I').put((byte)'I').putShort((short)(bigTiff ? 43 : 42));
        if (bigTiff)
            data.putShort((short)8).putShort((short)0).putLong(16);
        else
            data.putInt(8);
        return data;
    }

    private static void putTag(ByteBuffer data, int tagId, int value)
    {
        putTag(data, tagId, value, false);
    }

    private static void putTag(ByteBuffer data, int tagId, int value, boolean bigTiff)
    {
        data.putShort((short)tagId).putShort((short)(bigTiff && tagId == ExifDirectoryBase.TAG_SUB_IFD_OFFSET ? 18 : 4));
        if (bigTiff)
            data.putLong(1).putLong(value);
        else
            data.putInt(1).putInt(value);
    }

    private static Metadata readTiff(ByteBuffer data) throws Exception
    {
        Metadata metadata = new Metadata();
        new TiffReader().processTiff(new ByteArrayReader(data.array()), new ExifTiffHandler(metadata, null, 0), 0);
        return metadata;
    }


    @Test
    public void testSharedTagValuesAreCopiedOnce() throws Exception
    {
        // 2,000 entries sharing one 64 KiB value: without sharing this retains
        // 131,072,000 bytes from an 89,550 byte file.
        ByteBuffer data = createSharedTagValues(2000, true);

        Metadata metadata = ImageMetadataReader.readMetadata(
            new ByteArrayInputStream(data.array()));

        assertFalse(metadata.hasErrors());
        assertEquals(2000, countByteArrayTags(metadata));
        assertEquals(64 * 1024, retainedByteArrayBytes(metadata));
    }

    @Test
    public void testOverlappingTagValuesAreBoundedByDataLength() throws Exception
    {
        // Each entry points one byte further into the same region, so no two
        // values are identical and sharing cannot help; the copies must stay
        // within the size of the data itself.
        ByteBuffer data = createSharedTagValues(100, false);

        Metadata metadata = readTiff(data);

        assertTrue(metadata.hasErrors());
        assertTrue(retainedByteArrayBytes(metadata) <= data.capacity());
    }

    @Test
    public void testTagValueCopyLimitCanBeRaisedByHandler() throws Exception
    {
        ByteBuffer data = createSharedTagValues(100, false);
        Metadata metadata = new Metadata();
        ExifTiffHandler handler = new ExifTiffHandler(metadata, null, 0)
        {
            @Override
            public long getMaxTotalTagValueBytes(long dataLength)
            {
                return Long.MAX_VALUE;
            }
        };

        new TiffReader().processTiff(new ByteArrayReader(data.array()), handler, 0);

        assertFalse(metadata.hasErrors());
        assertEquals(100, countByteArrayTags(metadata));
        assertTrue(retainedByteArrayBytes(metadata) > data.capacity());
    }

    private static ByteBuffer createSharedTagValues(int entries, boolean identical)
    {
        int valueSize = 64 * 1024;
        int ifdOffset = 8;
        int valueOffset = ifdOffset + 2 + entries * 12 + 4;
        ByteBuffer data = ByteBuffer.allocate(valueOffset + valueSize + entries)
            .order(ByteOrder.LITTLE_ENDIAN);
        data.put((byte)'I').put((byte)'I').putShort((short)42).putInt(ifdOffset);
        data.putShort((short)entries);
        for (int i = 0; i < entries; i++) {
            data.putShort((short)(0xF000 + i)); // private tag IDs
            data.putShort((short)7);            // UNDEFINED
            data.putInt(valueSize);
            data.putInt(identical ? valueOffset : valueOffset + i);
        }
        data.putInt(0);
        return data;
    }

    private static int countByteArrayTags(Metadata metadata)
    {
        int count = 0;
        for (Directory directory : metadata.getDirectories())
            for (Tag tag : directory.getTags())
                if (directory.getObject(tag.getTagType()) instanceof byte[])
                    count++;
        return count;
    }

    private static long retainedByteArrayBytes(Metadata metadata)
    {
        IdentityHashMap<byte[], Boolean> seen = new IdentityHashMap<byte[], Boolean>();
        long retained = 0;
        for (Directory directory : metadata.getDirectories())
            for (Tag tag : directory.getTags()) {
                Object value = directory.getObject(tag.getTagType());
                if (value instanceof byte[] && seen.put((byte[])value, Boolean.TRUE) == null)
                    retained += ((byte[])value).length;
            }
        return retained;
    }
}
