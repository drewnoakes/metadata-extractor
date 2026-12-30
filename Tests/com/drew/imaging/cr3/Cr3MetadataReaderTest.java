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
package com.drew.imaging.cr3;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.isobmff.IsoBox;
import com.drew.imaging.isobmff.IsoBoxContext;
import com.drew.imaging.isobmff.IsoBoxReader;
import com.drew.imaging.isobmff.IsoBoxReaders;
import com.drew.lang.SequentialReader;
import com.drew.lang.annotations.NotNull;
import com.drew.lang.annotations.Nullable;
import com.drew.metadata.Metadata;
import com.drew.metadata.Directory;
import com.drew.metadata.cr3.Cr3Directory;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import com.drew.metadata.exif.makernotes.CanonMakernoteDirectory;
import com.drew.metadata.xmp.XmpDirectory;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class Cr3MetadataReaderTest
{
    @Test
    public void testStandardAndLargeFileType() throws Exception
    {
        byte[] payload = join(ascii("crx "), new byte[] {0, 0, 0, 1}, ascii("crx isom"));
        ByteArrayOutputStream large = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(large);
        out.writeInt(1);
        out.writeBytes("ftyp");
        out.writeLong(payload.length + 16);
        out.write(payload);
        for (byte[] bytes : new byte[][] {box("ftyp", payload), large.toByteArray()}) {
            Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(bytes));
            Cr3Directory directory = metadata.getFirstDirectoryOfType(Cr3Directory.class);
            assertNotNull(directory);
            assertFalse(metadata.hasErrors());
            assertEquals("crx ", directory.getString(Cr3Directory.TAG_MAJOR_BRAND));
            assertEquals(1, directory.getLong(Cr3Directory.TAG_MINOR_VERSION));
            assertArrayEquals(new String[] {"crx ", "isom"},
                directory.getStringArray(Cr3Directory.TAG_COMPATIBLE_BRANDS));
        }
    }

    @Test
    public void testTiffDirectoriesAndImageDimensions() throws Exception
    {
        byte[] canon = join(
            box("CMT1", tiff(ExifIFD0Directory.TAG_IMAGE_WIDTH, 640)),
            box("CMT2", tiff(ExifSubIFDDirectory.TAG_ISO_EQUIVALENT, 100)),
            box("CMT3", tiff(CanonMakernoteDirectory.TAG_CANON_SERIAL_NUMBER, 1234)),
            box("CMT4", tiff(GpsDirectory.TAG_ALTITUDE_REF, 0)),
            box("CNCV", join(ascii("CanonCR3"), new byte[2])),
            box("THMB", ByteBuffer.allocate(16).putInt(0).putShort((short)160).putShort((short)120).array()));
        byte[] preview = ByteBuffer.allocate(26)
            .putLong(0).putInt(18).put(ascii("PRVW")).putInt(0).putShort((short)0)
            .putShort((short)1620).putShort((short)1080).array();
        Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(join(
            box("moov", box("uuid", join(Cr3Readers.USERTYPE_CANON_MAIN, canon))),
            box("uuid", join(Cr3Readers.USERTYPE_CANON_PREVIEW, preview)))));
        assertFalse(metadata.hasErrors());
        assertEquals(640, metadata.getFirstDirectoryOfType(ExifIFD0Directory.class).getInt(ExifIFD0Directory.TAG_IMAGE_WIDTH));
        assertEquals(100, metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class).getInt(ExifSubIFDDirectory.TAG_ISO_EQUIVALENT));
        assertEquals(1234, metadata.getFirstDirectoryOfType(CanonMakernoteDirectory.class).getInt(CanonMakernoteDirectory.TAG_CANON_SERIAL_NUMBER));
        assertEquals(0, metadata.getFirstDirectoryOfType(GpsDirectory.class).getInt(GpsDirectory.TAG_ALTITUDE_REF));
        Cr3Directory directory = metadata.getFirstDirectoryOfType(Cr3Directory.class);
        assertEquals("CanonCR3", directory.getString(Cr3Directory.TAG_COMPRESSOR_VERSION));
        assertEquals(160, directory.getInt(Cr3Directory.TAG_THUMBNAIL_WIDTH));
        assertEquals(120, directory.getInt(Cr3Directory.TAG_THUMBNAIL_HEIGHT));
        assertEquals(1620, directory.getInt(Cr3Directory.TAG_PREVIEW_WIDTH));
        assertEquals(1080, directory.getInt(Cr3Directory.TAG_PREVIEW_HEIGHT));
        assertHierarchy(metadata, 0);
    }

    @Test
    public void testAllCmtOrders() throws Exception
    {
        for (int a = 1; a <= 4; a++) {
            for (int b = 1; b <= 4; b++) {
                for (int c = 1; c <= 4; c++) {
                    for (int d = 1; d <= 4; d++) {
                        if (a == b || a == c || a == d || b == c || b == d || c == d)
                            continue;
                        Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(canon(
                            join(cmt(a), cmt(b), cmt(c), cmt(d)))));
                        assertFalse(metadata.hasErrors());
                        assertHierarchy(metadata, 0);
                    }
                }
            }
        }
    }

    @Test
    public void testSeparateUuidAndExtractionContexts() throws Exception
    {
        Metadata metadata = new Metadata();
        byte[] bytes = join(canon(join(cmt(1), cmt(2), cmt(3), cmt(4))),
            canon(join(cmt(4), cmt(3), cmt(2), cmt(1))));
        Cr3MetadataReader.extract(new ByteArrayInputStream(bytes), metadata);
        Cr3MetadataReader.extract(new ByteArrayInputStream(bytes), metadata);
        assertEquals(18, metadata.getDirectoryCount());
        for (int i = 0; i < 4; i++)
            assertHierarchy(metadata, i);
        List<Cr3Directory> containers = new ArrayList<Cr3Directory>(metadata.getDirectoriesOfType(Cr3Directory.class));
        List<ExifIFD0Directory> roots = new ArrayList<ExifIFD0Directory>(metadata.getDirectoriesOfType(ExifIFD0Directory.class));
        assertSame(containers.get(0), roots.get(0).getParent());
        assertSame(containers.get(0), roots.get(1).getParent());
        assertSame(containers.get(1), roots.get(2).getParent());
        assertSame(containers.get(1), roots.get(3).getParent());
    }

    @Test
    public void testMissingAndDuplicateParentsFallBackToContainer() throws Exception
    {
        for (byte[] payload : new byte[][] {
            join(cmt(2), cmt(3), cmt(4)),
            join(cmt(1), cmt(2), cmt(3), cmt(4), cmt(1))
        }) {
            Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(canon(payload)));
            Cr3Directory container = metadata.getFirstDirectoryOfType(Cr3Directory.class);
            ExifSubIFDDirectory exif = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
            assertSame(container, exif.getParent());
            assertSame(container, metadata.getFirstDirectoryOfType(GpsDirectory.class).getParent());
            assertSame(exif, metadata.getFirstDirectoryOfType(CanonMakernoteDirectory.class).getParent());
        }
        for (byte[] payload : new byte[][] {join(cmt(1), cmt(3)), join(cmt(1), cmt(2), cmt(3), cmt(2))}) {
            Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(canon(payload)));
            assertSame(metadata.getFirstDirectoryOfType(Cr3Directory.class),
                metadata.getFirstDirectoryOfType(CanonMakernoteDirectory.class).getParent());
        }
    }

    @Test
    public void testParentsNeverComeFromAnotherUuid() throws Exception
    {
        Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(join(
            canon(cmt(1)), canon(cmt(2)), canon(cmt(3)), canon(cmt(4)))));
        Cr3Directory container = metadata.getFirstDirectoryOfType(Cr3Directory.class);
        for (Directory child : metadata.getDirectories()) {
            if (child != container)
                assertSame(container, child.getParent());
        }
    }

    @Test
    public void testNestedTiffRelationshipsAreRetained() throws Exception
    {
        byte[] nested = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
            .put((byte)'I').put((byte)'I').putShort((short)42).putInt(8)
            .putShort((short)1).putShort((short)0x8769).putShort((short)4)
            .putInt(1).putInt(26).putInt(0).putShort((short)0).putInt(0).array();
        Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(canon(
            join(box("CMT1", nested), cmt(2), cmt(3), cmt(4)))));
        List<ExifSubIFDDirectory> exifs = new ArrayList<ExifSubIFDDirectory>(metadata.getDirectoriesOfType(ExifSubIFDDirectory.class));
        assertEquals(2, exifs.size());
        assertSame(metadata.getFirstDirectoryOfType(ExifIFD0Directory.class), exifs.get(0).getParent());
        assertSame(exifs.get(1), metadata.getFirstDirectoryOfType(CanonMakernoteDirectory.class).getParent());
    }

    @Test
    public void testEofTerminatedXmpAndFileTypeDetection() throws Exception
    {
        byte[] xmp = ascii("<x:xmpmeta xmlns:x='adobe:ns:meta/'>"
            + "<rdf:RDF xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#'>"
            + "<rdf:Description rdf:about='' xmlns:xmp='http://ns.adobe.com/xap/1.0/' xmp:Rating='3'/>"
            + "</rdf:RDF></x:xmpmeta>");
        byte[] bytes = join(
            box("ftyp", join(ascii("crx "), new byte[4], ascii("isom"))),
            new byte[4], ascii("uuid"), Cr3Readers.USERTYPE_CANON_XMP, xmp);
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        assertFalse(metadata.hasErrors());
        XmpDirectory directory = metadata.getFirstDirectoryOfType(XmpDirectory.class);
        assertNotNull(directory);
        assertEquals("3", directory.getXmpProperties().get("xmp:Rating"));
        assertSame(metadata.getFirstDirectoryOfType(Cr3Directory.class), directory.getParent());
    }

    private static void assertHierarchy(Metadata metadata, int index)
    {
        List<ExifIFD0Directory> ifd0s = new ArrayList<ExifIFD0Directory>(metadata.getDirectoriesOfType(ExifIFD0Directory.class));
        List<ExifSubIFDDirectory> exifs = new ArrayList<ExifSubIFDDirectory>(metadata.getDirectoriesOfType(ExifSubIFDDirectory.class));
        List<CanonMakernoteDirectory> makers = new ArrayList<CanonMakernoteDirectory>(metadata.getDirectoriesOfType(CanonMakernoteDirectory.class));
        List<GpsDirectory> gps = new ArrayList<GpsDirectory>(metadata.getDirectoriesOfType(GpsDirectory.class));
        assertSame(ifd0s.get(index), exifs.get(index).getParent());
        assertSame(ifd0s.get(index), gps.get(index).getParent());
        assertSame(exifs.get(index), makers.get(index).getParent());
    }

    private static byte[] cmt(int index) throws IOException
    {
        return box("CMT" + index, tiff(0x1234, index));
    }

    private static byte[] canon(byte[] payload) throws IOException
    {
        return box("moov", box("uuid", join(Cr3Readers.USERTYPE_CANON_MAIN, payload)));
    }

    @Test
    public void testPreviewJpegIsSkipped() throws Exception
    {
        byte[] jpeg = new byte[1024 * 1024];
        byte[] preview = join(ByteBuffer.allocate(26)
            .putLong(0).putInt(18 + jpeg.length).put(ascii("PRVW")).putInt(0).putShort((short)0)
            .putShort((short)1620).putShort((short)1080).array(), jpeg);
        byte[] xmp = ascii("<x:xmpmeta xmlns:x='adobe:ns:meta/'>"
            + "<rdf:RDF xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#'>"
            + "<rdf:Description rdf:about='' xmlns:xmp='http://ns.adobe.com/xap/1.0/' xmp:Rating='3'/>"
            + "</rdf:RDF></x:xmpmeta>");
        Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(join(
            box("uuid", join(Cr3Readers.USERTYPE_CANON_PREVIEW, preview)),
            box("uuid", join(Cr3Readers.USERTYPE_CANON_XMP, xmp)))));
        assertFalse(metadata.hasErrors());
        Cr3Directory directory = metadata.getFirstDirectoryOfType(Cr3Directory.class);
        assertEquals(1620, directory.getInt(Cr3Directory.TAG_PREVIEW_WIDTH));
        assertEquals(1080, directory.getInt(Cr3Directory.TAG_PREVIEW_HEIGHT));
        assertEquals("3", metadata.getFirstDirectoryOfType(XmpDirectory.class).getXmpProperties().get("xmp:Rating"));
    }

    @Test
    public void testJpegLocations() throws Exception
    {
        byte[] thumbnail = join(new byte[] {(byte) 0xFF, (byte) 0xD8}, new byte[30]);
        byte[] preview = join(new byte[] {(byte) 0xFF, (byte) 0xD8}, new byte[100]);
        byte[] file = join(
            box("ftyp", join(ascii("crx "), new byte[4], ascii("crx isom"))),
            box("moov", box("uuid", join(Cr3Readers.USERTYPE_CANON_MAIN,
                box("THMB", join(jpegRecordHeader(4, 8, 160, 120, thumbnail.length), thumbnail))))),
            box("uuid", join(Cr3Readers.USERTYPE_CANON_PREVIEW, new byte[8],
                box("PRVW", join(jpegRecordHeader(6, 12, 1620, 1080, preview.length), preview)))),
            box("mdat", new byte[64]));
        Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(file));
        assertFalse(metadata.hasErrors());
        Cr3Directory directory = metadata.getFirstDirectoryOfType(Cr3Directory.class);
        assertEquals(160, directory.getInt(Cr3Directory.TAG_THUMBNAIL_WIDTH));
        assertEquals(1080, directory.getInt(Cr3Directory.TAG_PREVIEW_HEIGHT));
        assertArrayEquals(thumbnail, slice(file, directory.getLong(Cr3Directory.TAG_THUMBNAIL_OFFSET),
            directory.getLong(Cr3Directory.TAG_THUMBNAIL_LENGTH)));
        assertArrayEquals(preview, slice(file, directory.getLong(Cr3Directory.TAG_PREVIEW_OFFSET),
            directory.getLong(Cr3Directory.TAG_PREVIEW_LENGTH)));
    }

    @Test
    public void testJpegLengthBeyondTheBox() throws Exception
    {
        byte[] preview = new byte[100];
        Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(
            box("uuid", join(Cr3Readers.USERTYPE_CANON_PREVIEW, new byte[8],
                box("PRVW", join(jpegRecordHeader(6, 12, 1620, 1080, preview.length + 1), preview))))));
        Cr3Directory directory = metadata.getFirstDirectoryOfType(Cr3Directory.class);
        assertEquals(1620, directory.getInt(Cr3Directory.TAG_PREVIEW_WIDTH));
        assertFalse(directory.containsTag(Cr3Directory.TAG_PREVIEW_OFFSET));
        assertFalse(directory.containsTag(Cr3Directory.TAG_PREVIEW_LENGTH));
        assertTrue(directory.hasErrors());
    }

    @Test
    public void testProblemsGoToTheErrorHandler() throws Exception
    {
        byte[] preview = new byte[100];
        byte[] file = join(
            box("moov", box("uuid", join(Cr3Readers.USERTYPE_CANON_MAIN, box("CMT1", ascii("not a TIFF"))))),
            box("uuid", join(Cr3Readers.USERTYPE_CANON_PREVIEW, new byte[8],
                box("PRVW", join(jpegRecordHeader(6, 12, 1620, 1080, preview.length + 1), preview)))));
        final List<String> errors = new ArrayList<String>();
        Metadata metadata = new Metadata();
        IsoBoxContext root = Cr3MetadataReader.newRoot(metadata, new IsoBoxContext.ErrorHandler()
        {
            @Override
            public void error(@Nullable IsoBox box, @NotNull String message, @Nullable IOException cause)
            {
                errors.add(message);
            }
        });
        Cr3MetadataReader.compile(Cr3MetadataReader.ALL_READERS).read(new ByteArrayInputStream(file), root);
        assertEquals(errors.toString(), 2, errors.size());
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testMalformedFileTypeKeepsLaterBoxes() throws Exception
    {
        Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(join(
            box("ftyp", new byte[] {1, 2}),
            box("uuid", join(Cr3Readers.USERTYPE_CANON_PREVIEW, new byte[8],
                box("PRVW", jpegRecordHeader(6, 12, 1620, 1080, 0)))))));
        Cr3Directory directory = metadata.getFirstDirectoryOfType(Cr3Directory.class);
        assertTrue(directory.hasErrors());
        assertEquals(1620, directory.getInt(Cr3Directory.TAG_PREVIEW_WIDTH));
    }

    @Test
    public void testPreviewToEndOfInput() throws Exception
    {
        byte[] preview = {(byte) 0xff, (byte) 0xd8, 1, 2, (byte) 0xff, (byte) 0xd9};
        byte[] file = join(new byte[] {0, 0, 0, 0}, ascii("uuid"), Cr3Readers.USERTYPE_CANON_PREVIEW, new byte[8],
            new byte[] {0, 0, 0, 0}, ascii("PRVW"), jpegRecordHeader(6, 12, 1620, 1080, preview.length), preview);
        Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(file));
        Cr3Directory directory = metadata.getFirstDirectoryOfType(Cr3Directory.class);
        assertFalse(metadata.hasErrors());
        assertArrayEquals(preview, slice(file, directory.getLong(Cr3Directory.TAG_PREVIEW_OFFSET),
            directory.getLong(Cr3Directory.TAG_PREVIEW_LENGTH)));
    }

    @Test
    public void testTruncatedJpegGetsNoLocation() throws Exception
    {
        byte[] preview = new byte[100];
        byte[] file = box("uuid", join(Cr3Readers.USERTYPE_CANON_PREVIEW, new byte[8],
            box("PRVW", join(jpegRecordHeader(6, 12, 1620, 1080, preview.length), preview))));
        byte[] truncated = java.util.Arrays.copyOf(file, file.length - 10);
        Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(truncated) {
            @Override
            public synchronized long skip(long n)
            {
                super.skip(n);
                return n;
            }
        });
        Cr3Directory directory = metadata.getFirstDirectoryOfType(Cr3Directory.class);
        assertEquals(1620, directory.getInt(Cr3Directory.TAG_PREVIEW_WIDTH));
        assertFalse(directory.containsTag(Cr3Directory.TAG_PREVIEW_OFFSET));
        assertTrue(directory.hasErrors());
    }

    @Test
    public void testLaterRecordWithoutJpegKeepsTheEarlierOne() throws Exception
    {
        byte[] preview = new byte[100];
        byte[] valid = box("uuid", join(Cr3Readers.USERTYPE_CANON_PREVIEW, new byte[8],
            box("PRVW", join(jpegRecordHeader(6, 12, 1620, 1080, preview.length), preview))));
        byte[] invalid = box("uuid", join(Cr3Readers.USERTYPE_CANON_PREVIEW, new byte[8],
            box("PRVW", join(jpegRecordHeader(6, 12, 800, 600, preview.length + 1), preview))));
        byte[] file = join(valid, invalid);
        Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(file));
        Cr3Directory directory = metadata.getFirstDirectoryOfType(Cr3Directory.class);
        assertEquals(1620, directory.getInt(Cr3Directory.TAG_PREVIEW_WIDTH));
        assertEquals(1080, directory.getInt(Cr3Directory.TAG_PREVIEW_HEIGHT));
        assertArrayEquals(preview, slice(file, directory.getLong(Cr3Directory.TAG_PREVIEW_OFFSET),
            directory.getLong(Cr3Directory.TAG_PREVIEW_LENGTH)));
        assertTrue(directory.hasErrors());
    }

    /** The preview reader replaced by one with a callback gets the image data in the same pass. */
    @Test
    public void testPreviewImageInOnePass() throws Exception
    {
        final byte[] image = {(byte) 0xff, (byte) 0xd8, 1, 2, 3, (byte) 0xff, (byte) 0xd9};
        byte[] file = join(box("ftyp", join(ascii("crx "), new byte[4])),
            box("uuid", join(Cr3Readers.USERTYPE_CANON_PREVIEW, new byte[8],
                box("PRVW", join(jpegRecordHeader(6, 12, 1620, 1080, image.length), image)))),
            box("uuid", join(Cr3Readers.USERTYPE_CANON_XMP, ascii("<x:xmpmeta xmlns:x='adobe:ns:meta/'/>"))));
        List<IsoBoxReader> readers = new ArrayList<IsoBoxReader>(Cr3MetadataReader.ALL_READERS);
        assertTrue(readers.remove(Cr3MetadataReader.PREVIEW_READER));
        readers.add(Cr3MetadataReader.previewReader(new Cr3MetadataReader.ImageCallback()
        {
            @Override
            public void image(@NotNull IsoBoxContext box, @NotNull SequentialReader data, long length) throws IOException
            {
                box.root().get(Previews.class).images.add(data.getBytes((int) length));
                try {
                    data.getByte();
                    fail();
                } catch (EOFException expected) {
                }
            }
        }));
        IsoBoxReaders walk = Cr3MetadataReader.compile(readers);

        for (int i = 0; i < 2; i++) {
            Metadata metadata = new Metadata();
            IsoBoxContext root = Cr3MetadataReader.newRoot(metadata, null);
            Previews previews = new Previews();
            root.put(Previews.class, previews);
            walk.read(new ByteArrayInputStream(file), root);

            assertEquals(1, previews.images.size());
            assertArrayEquals(image, previews.images.get(0));
            Cr3Directory directory = metadata.getFirstDirectoryOfType(Cr3Directory.class);
            assertEquals(1620, directory.getInt(Cr3Directory.TAG_PREVIEW_WIDTH));
            assertArrayEquals(image, slice(file, directory.getLong(Cr3Directory.TAG_PREVIEW_OFFSET),
                directory.getLong(Cr3Directory.TAG_PREVIEW_LENGTH)));
            assertNotNull(metadata.getFirstDirectoryOfType(XmpDirectory.class));
            assertFalse(metadata.hasErrors());
        }
    }

    /**
     * The callback gets the whole image from a stream that hands out a byte at a time and
     * reports nothing available, as a decompressing stream may.
     */
    @Test
    public void testPreviewImageFromATricklingStream() throws Exception
    {
        byte[] image = new byte[40 * 1024];
        for (int i = 0; i < image.length; i++)
            image[i] = (byte) i;
        byte[] file = join(box("ftyp", join(ascii("crx "), new byte[4])),
            box("uuid", join(Cr3Readers.USERTYPE_CANON_PREVIEW, new byte[8],
                box("PRVW", join(jpegRecordHeader(6, 12, 1620, 1080, image.length), image)))));
        final List<byte[]> images = new ArrayList<byte[]>();
        List<IsoBoxReader> readers = new ArrayList<IsoBoxReader>(Cr3MetadataReader.ALL_READERS);
        readers.remove(Cr3MetadataReader.PREVIEW_READER);
        readers.add(Cr3MetadataReader.previewReader(new Cr3MetadataReader.ImageCallback()
        {
            @Override
            public void image(@NotNull IsoBoxContext box, @NotNull SequentialReader data, long length) throws IOException
            {
                images.add(data.getBytes((int) length));
            }
        }));
        InputStream trickle = new FilterInputStream(new ByteArrayInputStream(file))
        {
            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException
            {
                return super.read(buffer, offset, Math.min(length, 1));
            }

            @Override
            public int available()
            {
                return 0;
            }
        };
        Metadata metadata = Cr3MetadataReader.readMetadata(trickle, readers);
        assertEquals(1, images.size());
        assertArrayEquals(image, images.get(0));
        assertFalse(metadata.hasErrors());
    }

    /** A callback that reads nothing leaves the image data skipped and the location set. */
    @Test
    public void testUnreadPreviewImageIsSkipped() throws Exception
    {
        byte[] image = new byte[40 * 1024];
        byte[] file = join(box("uuid", join(Cr3Readers.USERTYPE_CANON_PREVIEW, new byte[8],
                box("PRVW", join(jpegRecordHeader(6, 12, 1620, 1080, image.length), image)))),
            box("ftyp", join(ascii("crx "), new byte[4])));
        List<IsoBoxReader> readers = new ArrayList<IsoBoxReader>(Cr3MetadataReader.ALL_READERS);
        readers.remove(Cr3MetadataReader.PREVIEW_READER);
        readers.add(Cr3MetadataReader.previewReader(new Cr3MetadataReader.ImageCallback()
        {
            @Override
            public void image(@NotNull IsoBoxContext box, @NotNull SequentialReader data, long length)
            {
            }
        }));
        Metadata metadata = Cr3MetadataReader.readMetadata(new ByteArrayInputStream(file), readers);
        Cr3Directory directory = metadata.getFirstDirectoryOfType(Cr3Directory.class);
        assertEquals(image.length, directory.getLong(Cr3Directory.TAG_PREVIEW_LENGTH));
        assertEquals("crx ", directory.getString(Cr3Directory.TAG_MAJOR_BRAND));
        assertFalse(metadata.hasErrors());
    }

    private static final class Previews
    {
        final List<byte[]> images = new ArrayList<byte[]>();
    }

    private static byte[] jpegRecordHeader(int dimensionsAt, int lengthAt, int width, int height, int length)
    {
        return ByteBuffer.allocate(16)
            .putShort(dimensionsAt, (short) width).putShort(dimensionsAt + 2, (short) height)
            .putInt(lengthAt, length).array();
    }

    private static byte[] slice(byte[] bytes, long offset, long length)
    {
        return java.util.Arrays.copyOfRange(bytes, (int) offset, (int) (offset + length));
    }

    private static byte[] tiff(int tag, int value)
    {
        return ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN)
            .put((byte)'I').put((byte)'I').putShort((short)42).putInt(8)
            .putShort((short)1).putShort((short)tag).putShort((short)3)
            .putInt(1).putShort((short)value).putShort((short)0).putInt(0).array();
    }

    private static byte[] ascii(String value)
    {
        return value.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] box(String type, byte[] payload) throws IOException
    {
        return join(ByteBuffer.allocate(8).putInt(payload.length + 8).put(ascii(type)).array(), payload);
    }

    private static byte[] join(byte[]... parts) throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (byte[] part : parts)
            bytes.write(part);
        return bytes.toByteArray();
    }
}
