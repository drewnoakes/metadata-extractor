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
package com.drew.metadata.exif;

import com.drew.imaging.jpeg.JpegSegmentType;
import com.drew.lang.ByteArrayReader;
import com.drew.lang.Charsets;
import com.drew.lang.Rational;
import com.drew.lang.annotations.NotNull;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.makernotes.OlympusMakernoteDirectory;
import com.drew.tools.FileUtil;
import org.junit.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;

import static org.junit.Assert.*;

/**
 * JUnit test case for class ExifReader.
 *
 * @author Drew Noakes https://drewnoakes.com
 */
public class ExifReaderTest
{
    @NotNull
    public static Metadata processBytes(@NotNull String filePath) throws IOException
    {
        Metadata metadata = new Metadata();
        byte[] bytes = FileUtil.readBytes(filePath);
        new ExifReader().extract(new ByteArrayReader(bytes), metadata, ExifReader.JPEG_SEGMENT_PREAMBLE.length(), null);
        return metadata;
    }

    @NotNull
    public static <T extends Directory> T processBytes(@NotNull String filePath, @NotNull Class<T> directoryClass) throws IOException
    {
        T directory = processBytes(filePath).getFirstDirectoryOfType(directoryClass);
        assertNotNull(directory);
        return directory;
    }

    @Test
    public void testTiffAsciiRetainsAllCountedBytes() throws Exception
    {
        String[] fields = { "42\0other\0", "A\0other\0", "\0other\0", "12345" };
        String[] texts = { "42", "A", "", "12345" };
        int[] numbers = { 42, 65, 0, 12345 };
        for (int i = 0; i < fields.length; i++) {
            byte[] bytes = fields[i].getBytes(Charsets.ASCII);
            byte[] header = {
                'I', 'I', 42, 0, 8, 0, 0, 0,
                1, 0,
                0x0e, 0x01, 2, 0, (byte)bytes.length, 0, 0, 0, 26, 0, 0, 0, // ImageDescription
                0, 0, 0, 0
            };
            byte[] tiff = ByteBuffer.allocate(header.length + bytes.length).put(header).put(bytes).array();
            Metadata metadata = new Metadata();
            new ExifReader().extract(new ByteArrayReader(tiff), metadata, 0, null);
            ExifIFD0Directory directory = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
            int tag = ExifDirectoryBase.TAG_IMAGE_DESCRIPTION;
            assertNotNull(directory);
            assertFalse(metadata.hasErrors());
            assertArrayEquals(bytes, directory.getStringValue(tag).getBytes());
            assertArrayEquals(bytes, directory.getByteArray(tag));
            assertEquals(texts[i], directory.getString(tag));
            assertEquals(texts[i], directory.getString(tag, Charsets.ASCII.name()));
            assertEquals(numbers[i], directory.getInt(tag));
            assertEquals(numbers[i], directory.getLong(tag));
        }
    }

    @Test
    public void testOlympusCameraIdUsesTiffFieldType() throws Exception
    {
        byte[] cameraId = { 'A', 0, (byte)0xC3, (byte)0xA9 };
        for (byte type : new byte[] { 2, 7 }) {
            byte[] tiff = {
                'I', 'I', 42, 0, 8, 0, 0, 0,
                1, 0,
                0x69, (byte)0x87, 4, 0, 1, 0, 0, 0, 26, 0, 0, 0, // Exif SubIFD
                0, 0, 0, 0,
                1, 0,
                0x7c, (byte)0x92, 7, 0, 26, 0, 0, 0, 44, 0, 0, 0, // Maker note
                0, 0, 0, 0,
                'O', 'L', 'Y', 'M', 'P', 0, 1, 0,
                1, 0,
                0x09, 0x02, type, 0, 4, 0, 0, 0, cameraId[0], cameraId[1], cameraId[2], cameraId[3],
                0, 0, 0, 0
            };
            Metadata metadata = new Metadata();
            new ExifReader().extract(new ByteArrayReader(tiff), metadata, 0, null);
            OlympusMakernoteDirectory directory = metadata.getFirstDirectoryOfType(OlympusMakernoteDirectory.class);
            int tag = OlympusMakernoteDirectory.TAG_CAMERA_ID;
            assertNotNull(directory);
            assertFalse(metadata.hasErrors());
            assertArrayEquals(cameraId, directory.getByteArray(tag));
            assertEquals(type == 2 ? "A" : "A\0\u00e9", directory.getDescription(tag));
        }
    }

    @SuppressWarnings("ConstantConditions")
    @Test
    public void testExtractWithNullDataThrows() throws Exception
    {
        try{
            new ExifReader().readJpegSegments(null, new Metadata(), JpegSegmentType.APP1);
            fail("Exception expected");
        } catch (NullPointerException npe) {
            // passed
        }
    }

    @Test
    public void testLoadFujifilmJpeg() throws Exception
    {
        ExifSubIFDDirectory directory = ExifReaderTest.processBytes("Tests/Data/withExif.jpg.app1", ExifSubIFDDirectory.class);

        final String description = directory.getDescription(ExifSubIFDDirectory.TAG_ISO_EQUIVALENT);
        assertNotNull(description);
        assertEquals("80", description);
        // TODO decide if this should still be returned -- it was being calculated upon setting of a related tag
//      assertEquals("F9", directory.getDescription(ExifSubIFDDirectory.TAG_APERTURE));
    }

    @Test
    public void testReadJpegSegmentWithNoExifData() throws Exception
    {
        byte[] badExifData = new byte[]{ 1,2,3,4,5,6,7,8,9,10 };
        Metadata metadata = new Metadata();
        ArrayList<byte[]> segments = new ArrayList<byte[]>();
        segments.add(badExifData);
        new ExifReader().readJpegSegments(segments, metadata, JpegSegmentType.APP1);
        assertEquals(0, metadata.getDirectoryCount());
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testLong8AndSLong8Values() throws Exception
    {
        // LONG8 (16) and SLONG8 (17) are BigTIFF data formats that also occur in
        // regular TIFF streams, e.g. Apple maker notes store the Live Photo video
        // index (tag 0x0017) as LONG8
        byte[] exifData = new byte[] {
            'E','x','i','f',0,0,
            'M','M', 0,42, 0,0,0,8,                 // TIFF header, IFD0 at offset 8
            0,2,                                    // two entries
            0x10,0x01, 0,16, 0,0,0,1, 0,0,0,38,     // tag 0x1001, LONG8, count 1, value at offset 38
            0x10,0x02, 0,17, 0,0,0,1, 0,0,0,46,     // tag 0x1002, SLONG8, count 1, value at offset 46
            0,0,0,0,                                // next IFD offset (none)
            0,0,0,0, 0,0x50,(byte)0xA0,0x24,        // 5283876
            (byte)0xFF,(byte)0xFF,(byte)0xFF,(byte)0xFF,
            (byte)0xFF,(byte)0xFF,(byte)0xFF,(byte)0xD6 // -42
        };
        Metadata metadata = new Metadata();
        new ExifReader().extract(new ByteArrayReader(exifData), metadata, ExifReader.JPEG_SEGMENT_PREAMBLE.length(), null);
        ExifIFD0Directory directory = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
        assertNotNull(directory);
        assertFalse(metadata.hasErrors());
        assertEquals(5283876L, directory.getLong(0x1001));
        assertEquals(-42L, directory.getLong(0x1002));
    }

    @Test
    public void testCrashRegressionTest() throws Exception
    {
        // This image was created via a resize in ACDSee.
        // It seems to have a reference to an IFD starting outside the data segment.
        // I've noticed that ACDSee reports a Comment for this image, yet ExifReader doesn't report one.
        ExifSubIFDDirectory directory = ExifReaderTest.processBytes("Tests/Data/crash01.jpg.app1", ExifSubIFDDirectory.class);

        assertTrue(directory.getTagCount() > 0);
    }

    @Test
    public void testDateTime() throws Exception
    {
        ExifIFD0Directory directory = ExifReaderTest.processBytes("Tests/Data/manuallyAddedThumbnail.jpg.app1", ExifIFD0Directory.class);

        assertEquals("2002:11:27 18:00:35", directory.getString(ExifIFD0Directory.TAG_DATETIME));
    }

    @Test
    public void testThumbnailXResolution() throws Exception
    {
        ExifThumbnailDirectory directory = ExifReaderTest.processBytes("Tests/Data/manuallyAddedThumbnail.jpg.app1", ExifThumbnailDirectory.class);

        Rational rational = directory.getRational(ExifThumbnailDirectory.TAG_X_RESOLUTION);
        assertNotNull(rational);
        assertEquals(72, rational.getNumerator());
        assertEquals(1, rational.getDenominator());
    }

    @Test
    public void testThumbnailYResolution() throws Exception
    {
        ExifThumbnailDirectory directory = ExifReaderTest.processBytes("Tests/Data/manuallyAddedThumbnail.jpg.app1", ExifThumbnailDirectory.class);

        Rational rational = directory.getRational(ExifThumbnailDirectory.TAG_Y_RESOLUTION);
        assertNotNull(rational);
        assertEquals(72, rational.getNumerator());
        assertEquals(1, rational.getDenominator());
    }

    @Test
    public void testThumbnailOffset() throws Exception
    {
        ExifThumbnailDirectory directory = ExifReaderTest.processBytes("Tests/Data/manuallyAddedThumbnail.jpg.app1", ExifThumbnailDirectory.class);

        assertEquals(192, directory.getInt(ExifThumbnailDirectory.TAG_THUMBNAIL_OFFSET));
    }

    @Test
    public void testThumbnailLength() throws Exception
    {
        ExifThumbnailDirectory directory = ExifReaderTest.processBytes("Tests/Data/manuallyAddedThumbnail.jpg.app1", ExifThumbnailDirectory.class);

        assertEquals(2970, directory.getInt(ExifThumbnailDirectory.TAG_THUMBNAIL_LENGTH));
    }

    @Test
    public void testCompression() throws Exception
    {
        ExifThumbnailDirectory directory = ExifReaderTest.processBytes("Tests/Data/manuallyAddedThumbnail.jpg.app1", ExifThumbnailDirectory.class);

        // 6 means JPEG compression
        assertEquals(6, directory.getInt(ExifThumbnailDirectory.TAG_COMPRESSION));
    }

    @Test
    public void testStackOverflowOnRevisitationOfSameDirectory() throws Exception
    {
        // An error has been discovered in Exif data segments where a directory is referenced
        // repeatedly.  Thanks to Alistair Dickie for providing the sample data used in this
        // unit test.

        Metadata metadata = processBytes("Tests/Data/recursiveDirectories.jpg.app1");

        // Mostly we're just happy at this point that we didn't get stuck in an infinite loop.

        assertEquals(5, metadata.getDirectoryCount());
    }

    @Test
    public void testDifferenceImageAndThumbnailOrientations() throws Exception
    {
        // This metadata contains different orientations for the thumbnail and the main image.
        // These values used to be merged into a single directory, causing errors.
        // This unit test demonstrates correct behaviour.
        Metadata metadata = processBytes("Tests/Data/repeatedOrientationTagWithDifferentValues.jpg.app1");
        ExifIFD0Directory ifd0Directory = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
        ExifThumbnailDirectory thumbnailDirectory = metadata.getFirstDirectoryOfType(ExifThumbnailDirectory.class);

        assertNotNull(ifd0Directory);
        assertNotNull(thumbnailDirectory);

        assertEquals(1, ifd0Directory.getInt(ExifIFD0Directory.TAG_ORIENTATION));
        assertEquals(8, thumbnailDirectory.getInt(ExifThumbnailDirectory.TAG_ORIENTATION));
    }

/*
    public void testUncompressedYCbCrThumbnail() throws Exception
    {
        String fileName = "withUncompressedYCbCrThumbnail.jpg";
        String thumbnailFileName = "withUncompressedYCbCrThumbnail.bmp";
        Metadata metadata = new ExifReader(new File(fileName)).extract();
        ExifSubIFDDirectory directory = (ExifSubIFDDirectory)metadata.getOrCreateDirectory(ExifSubIFDDirectory.class);
        directory.writeThumbnail(thumbnailFileName);

        fileName = "withUncompressedYCbCrThumbnail2.jpg";
        thumbnailFileName = "withUncompressedYCbCrThumbnail2.bmp";
        metadata = new ExifReader(new File(fileName)).extract();
        directory = (ExifSubIFDDirectory)metadata.getOrCreateDirectory(ExifSubIFDDirectory.class);
        directory.writeThumbnail(thumbnailFileName);
        fileName = "withUncompressedYCbCrThumbnail3.jpg";
        thumbnailFileName = "withUncompressedYCbCrThumbnail3.bmp";
        metadata = new ExifReader(new File(fileName)).extract();
        directory = (ExifSubIFDDirectory)metadata.getOrCreateDirectory(ExifSubIFDDirectory.class);
        directory.writeThumbnail(thumbnailFileName);
        fileName = "withUncompressedYCbCrThumbnail4.jpg";
        thumbnailFileName = "withUncompressedYCbCrThumbnail4.bmp";
        metadata = new ExifReader(new File(fileName)).extract();
        directory = (ExifSubIFDDirectory)metadata.getOrCreateDirectory(ExifSubIFDDirectory.class);
        directory.writeThumbnail(thumbnailFileName);
    }

    public void testUncompressedRGBThumbnail() throws Exception
    {
        String fileName = "withUncompressedRGBThumbnail.jpg";
        String thumbnailFileName = "withUncompressedRGBThumbnail.bmp";
        Metadata metadata = new ExifReader(new File(fileName)).extract();
        ExifSubIFDDirectory directory = (ExifSubIFDDirectory)metadata.getOrCreateDirectory(ExifSubIFDDirectory.class);
        directory.writeThumbnail(thumbnailFileName);
    }
*/
}
