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
package com.drew.imaging.heif;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.isobmff.IsoBoxContext;
import com.drew.imaging.isobmff.IsoBoxReader;
import com.drew.imaging.isobmff.IsoBoxReaders;
import com.drew.imaging.isobmff.IsoItems;
import com.drew.imaging.isobmff.IsoStandardLayout;
import com.drew.imaging.mp4.Mp4MetadataReader;
import com.drew.lang.SequentialByteArrayReader;
import com.drew.lang.SequentialReader;
import com.drew.lang.annotations.NotNull;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.file.FileSystemDirectory;
import com.drew.metadata.file.FileTypeDirectory;
import com.drew.metadata.heif.HeifDirectory;
import com.drew.metadata.icc.IccDirectory;
import com.drew.metadata.mp4.Mp4Directory;
import com.drew.metadata.xmp.XmpDirectory;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class HeifMetadataReaderTest
{
    private static final int FTYP_LENGTH = 20;

    @Test
    public void testDeeplyNestedBoxesDoNotOverflowTheStack() throws Exception
    {
        // The walk only descends into containers on the way to a registered path, so a deep
        // chain of other containers is skipped as one box.
        for (int depth : new int[] {100, 101, 10000}) {
            HeifDirectory directory = readNestedContainers(depth);
            assertFalse(directory.hasErrors());
            assertEquals("heic", directory.getString(HeifDirectory.TAG_MAJOR_BRAND));
        }
    }

    @Test
    public void testXmpItemIsRead() throws Exception
    {
        Metadata metadata = readSingleItemFile("application/rdf+xml");

        XmpDirectory xmpDirectory = metadata.getFirstDirectoryOfType(XmpDirectory.class);
        assertNotNull(xmpDirectory);
        assertEquals("Test", xmpDirectory.getXmpProperties().get("xmp:CreatorTool"));
    }

    @Test
    public void testOtherMimeItemIsIgnored() throws Exception
    {
        Metadata metadata = readSingleItemFile("text/plain");

        assertNull(metadata.getFirstDirectoryOfType(XmpDirectory.class));
    }

    @Test
    public void testExtendedSizeBoxBeforeMeta() throws Exception
    {
        byte[] free = concat(int32(1), ascii("free"), new byte[] {0, 0, 0, 0, 0, 0, 0, 20}, new byte[4]);
        Metadata metadata = readSingleItemFile("application/rdf+xml", free, false);

        assertNotNull(metadata.getFirstDirectoryOfType(XmpDirectory.class));
    }

    @Test
    public void testUuidBoxBeforeMeta() throws Exception
    {
        byte[] uuid = concat(int32(28), ascii("uuid"), new byte[16], new byte[4]);
        Metadata metadata = readSingleItemFile("application/rdf+xml", uuid, false);

        assertNotNull(metadata.getFirstDirectoryOfType(XmpDirectory.class));
    }

    @Test
    public void testExtendedSizeMediaDataBeforeMeta() throws Exception
    {
        Metadata metadata = readSingleItemFile("application/rdf+xml", new byte[0], true);

        assertNotNull(metadata.getFirstDirectoryOfType(XmpDirectory.class));
    }

    @Test
    public void testExtendedSizeFileTypeBox() throws Exception
    {
        byte[] ftyp = concat(int32(1), ascii("ftyp"), int32(0), int32(28), ascii("heic"), new byte[4], ascii("mif1"));
        HeifDirectory directory = HeifMetadataReader.readMetadata(new ByteArrayInputStream(ftyp)).getFirstDirectoryOfType(HeifDirectory.class);

        assertNotNull(directory);
        assertEquals("heic", directory.getString(HeifDirectory.TAG_MAJOR_BRAND));
        assertArrayEquals(new String[] {"mif1"}, directory.getStringArray(HeifDirectory.TAG_COMPATIBLE_BRANDS));
    }

    @Test
    public void testReadMetadataFromSequentialReader()
    {
        byte[] ftyp = box("ftyp", concat(ascii("heic"), new byte[4], ascii("mif1")));
        SequentialReader reader = new SequentialByteArrayReader(ftyp);
        reader.setMotorolaByteOrder(false);

        HeifDirectory directory = HeifMetadataReader.readMetadata(reader).getFirstDirectoryOfType(HeifDirectory.class);

        assertNotNull(directory);
        assertFalse(directory.hasErrors());
        assertEquals("heic", directory.getString(HeifDirectory.TAG_MAJOR_BRAND));
    }

    @Test
    public void testExtendedSizeColourBox() throws Exception
    {
        // An ICC header declaring 132 bytes, followed by a tag count of zero
        byte[] icc = concat(int32(132), new byte[128]);
        byte[] colr = concat(int32(1), ascii("colr"), int32(0), int32(16 + 4 + icc.length), ascii("prof"), icc);
        byte[] hdlr = box("hdlr", concat(new byte[8], ascii("pict"), new byte[13]));
        byte[] meta = box("meta", concat(new byte[4], hdlr, box("iprp", box("ipco", colr))));
        byte[] ftyp = box("ftyp", concat(ascii("heic"), new byte[4], ascii("mif1")));
        IccDirectory directory = ImageMetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp, meta))).getFirstDirectoryOfType(IccDirectory.class);

        assertNotNull(directory);
        assertEquals(132, directory.getInt(IccDirectory.TAG_PROFILE_BYTE_COUNT));
    }

    @Test
    public void testExtendedSizeItemInfoEntry() throws Exception
    {
        Metadata metadata = readSingleItemFile("application/rdf+xml", new byte[0], false, true);

        assertNotNull(metadata.getFirstDirectoryOfType(XmpDirectory.class));
    }

    @Test
    public void testBoxSmallerThanItsHeader() throws Exception
    {
        byte[] free = concat(int32(1), ascii("free"), int32(0), int32(12));
        Metadata metadata = readSingleItemFile("application/rdf+xml", free, false);

        assertNotNull(metadata.getFirstDirectoryOfType(HeifDirectory.class));
    }

    @Test
    public void testItemInfoEntrySmallerThanItsHeader() throws Exception
    {
        byte[] ftyp = box("ftyp", concat(ascii("heic"), new byte[4], ascii("mif1")));
        byte[] hdlr = box("hdlr", concat(new byte[8], ascii("pict"), new byte[13]));
        // An extended-size infe declaring 12 bytes, and an infe whose size runs to the end of the file
        byte[][] entries = {concat(int32(1), ascii("infe"), int32(0), int32(12)), concat(int32(0), ascii("infe"))};
        for (byte[] infe : entries) {
            byte[] iinf = box("iinf", concat(new byte[] {0, 0, 0, 0, 0, 1}, infe));
            byte[] meta = box("meta", concat(new byte[4], hdlr, iinf));
            Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp, meta)));

            assertNotNull(metadata.getFirstDirectoryOfType(HeifDirectory.class));
        }
    }

    @Test
    public void testOversizedBoxReportsErrorRatherThanThrowing() throws Exception
    {
        // An accepted 'hdlr' box whose 32-bit size field is 0xFFFFFFFF. Its payload is buffered in
        // memory, and narrowed to int the length is negative, so without the bound the reader would
        // attempt new byte[negative] and throw NegativeArraySizeException.
        byte[] ftyp = box("ftyp", concat(ascii("heic"), new byte[4], ascii("mif1")));
        byte[] oversized = concat(int32(0xFFFFFFFF), ascii("hdlr"));
        HeifDirectory directory = ImageMetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp, oversized)))
            .getFirstDirectoryOfType(HeifDirectory.class);

        assertNotNull(directory);
        assertEquals("heic", directory.getString(HeifDirectory.TAG_MAJOR_BRAND));
    }

    @Test
    public void testOversizedContainerStillProcessesChildren() throws Exception
    {
        // A 'meta' container whose 32-bit size field is 0xFFFFFFFF. Containers are recursed into
        // rather than buffered, so the oversized size must not abort extraction of the well-formed
        // children (the bound applies only to boxes whose payload is read into memory).
        byte[] icc = concat(int32(132), new byte[128]);
        byte[] colr = concat(int32(1), ascii("colr"), int32(0), int32(16 + 4 + icc.length), ascii("prof"), icc);
        byte[] hdlr = box("hdlr", concat(new byte[8], ascii("pict"), new byte[13]));
        byte[] metaPayload = concat(new byte[4], hdlr, box("iprp", box("ipco", colr)));
        byte[] meta = concat(int32(0xFFFFFFFF), ascii("meta"), metaPayload);
        byte[] ftyp = box("ftyp", concat(ascii("heic"), new byte[4], ascii("mif1")));
        IccDirectory directory = ImageMetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp, meta)))
            .getFirstDirectoryOfType(IccDirectory.class);

        assertNotNull(directory);
        assertEquals(132, directory.getInt(IccDirectory.TAG_PROFILE_BYTE_COUNT));
    }

    @Test
    public void testHandlerAndItemDirectoriesRemainPeerRoots() throws Exception
    {
        Metadata xmpMetadata = readSingleItemFile("application/rdf+xml");
        assertHeifDirectoriesAreRoots(xmpMetadata, 2);
        XmpDirectory xmp = xmpMetadata.getFirstDirectoryOfType(XmpDirectory.class);
        assertNotNull(xmp);
        assertNull(xmp.getParent());

        byte[] tiff = new byte[] {0, 0, 0, 0, 'I', 'I', 42, 0, 8, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        Metadata exifMetadata = readSingleItemFile("Exif", "", tiff);
        assertHeifDirectoriesAreRoots(exifMetadata, 2);
        ExifIFD0Directory exif = exifMetadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
        assertNotNull(exif);
        assertFalse(exif.hasErrors());
        assertNull(exif.getParent());
    }

    @Test
    public void testColourInformationIccProfilesRemainRoots() throws Exception
    {
        for (String colourType : new String[] {"prof", "rICC"}) {
            byte[] hdlr = box("hdlr", concat(new byte[8], ascii("pict"), new byte[13]));
            byte[] colr = box("colr", concat(ascii(colourType), new byte[128]));
            byte[] meta = box("meta", concat(new byte[4], hdlr, box("iprp", box("ipco", colr))));
            byte[] ftyp = box("ftyp", concat(ascii("heic"), new byte[4], ascii("mif1")));

            Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp, meta)));

            assertHeifDirectoriesAreRoots(metadata, 2);
            IccDirectory icc = metadata.getFirstDirectoryOfType(IccDirectory.class);
            assertNotNull(colourType, icc);
            assertNull(colourType, icc.getParent());
        }
    }

    private static void assertHeifDirectoriesAreRoots(Metadata metadata, int expectedCount)
    {
        int count = 0;
        for (HeifDirectory directory : metadata.getDirectoriesOfType(HeifDirectory.class)) {
            assertNull(directory.getParent());
            count++;
        }
        assertEquals(expectedCount, count);
    }

    /** Reads a file whose 'meta' box describes a single 'mime' item, stored in 'mdat', holding an XMP packet. */
    @Test
    public void testXmpItemInIdat() throws Exception
    {
        byte[] xmp = xmp();
        byte[] file = itemFile(1, new int[][] {{0, xmp.length}}, xmp, new byte[0]);
        XmpDirectory directory = HeifMetadataReader.readMetadata(new ByteArrayInputStream(file)).getFirstDirectoryOfType(XmpDirectory.class);
        assertNotNull(directory);
        assertEquals("Test", directory.getXmpProperties().get("xmp:CreatorTool"));
    }

    @Test
    public void testXmpItemFromTwoExtents() throws Exception
    {
        byte[] xmp = xmp();
        int half = xmp.length / 2;
        byte[] mdat = concat(Arrays.copyOfRange(xmp, 0, half), new byte[16], Arrays.copyOfRange(xmp, half, xmp.length));
        int start = itemFile(0, new int[][] {{0, half}, {0, xmp.length - half}}, null, mdat).length - mdat.length;
        byte[] file = itemFile(0, new int[][] {{start, half}, {start + half + 16, xmp.length - half}}, null, mdat);
        XmpDirectory directory = HeifMetadataReader.readMetadata(new ByteArrayInputStream(file)).getFirstDirectoryOfType(XmpDirectory.class);
        assertNotNull(directory);
        assertEquals("Test", directory.getXmpProperties().get("xmp:CreatorTool"));
    }

    @Test
    public void testExtentsAreJoinedInLocationOrder() throws Exception
    {
        byte[] xmp = xmp();
        int half = xmp.length / 2;
        byte[] mdat = concat(Arrays.copyOfRange(xmp, half, xmp.length), Arrays.copyOfRange(xmp, 0, half));
        int start = itemFile(0, new int[][] {{0, half}, {0, xmp.length - half}}, null, mdat).length - mdat.length;
        byte[] file = itemFile(0, new int[][] {{start + xmp.length - half, half}, {start, xmp.length - half}}, null, mdat);
        XmpDirectory directory = HeifMetadataReader.readMetadata(new ByteArrayInputStream(file)).getFirstDirectoryOfType(XmpDirectory.class);
        assertNotNull(directory);
        assertEquals("Test", directory.getXmpProperties().get("xmp:CreatorTool"));
    }

    @Test
    public void testItemLocatedByItsBaseOffsetAlone() throws Exception
    {
        byte[] xmp = xmp();
        int start = itemFile(baseOffsetLocation(0, 0), null, xmp, "").length - xmp.length;
        byte[] file = itemFile(baseOffsetLocation(start, xmp.length), null, xmp, "");
        Metadata metadata = HeifMetadataReader.readMetadata(new ByteArrayInputStream(file));
        assertEquals("Test", metadata.getFirstDirectoryOfType(XmpDirectory.class).getXmpProperties().get("xmp:CreatorTool"));
        assertTrue(errors(metadata).isEmpty());
    }

    /** An iloc of version 0 as cavif writes it: no offset field, a 4-byte length and a 4-byte base offset, one item with one extent. */
    private static byte[] baseOffsetLocation(int baseOffset, int length)
    {
        return concat(new byte[] {0, 0, 0, 0, 0x04, 0x40, 0, 1, 0, 1, 0, 0}, int32(baseOffset), new byte[] {0, 1}, int32(length));
    }

    @Test
    public void testImageSequenceIsReadWithMp4AndHeifReaders() throws Exception
    {
        byte[] xmp = xmp();
        byte[] mvhd = box("mvhd", concat(new byte[12], int32(600), int32(1200), new byte[80]));
        byte[] hdlr = box("hdlr", concat(new byte[8], ascii("pict"), new byte[13]));
        byte[] file = concat(itemFile(1, new int[][] {{0, xmp.length}}, xmp, new byte[0]), box("moov", concat(mvhd, box("trak", box("mdia", hdlr)))));

        List<IsoBoxReader> readers = new ArrayList<IsoBoxReader>(HeifMetadataReader.ALL_READERS);
        readers.addAll(Mp4MetadataReader.ALL_READERS);
        readers.add(HeifMetadataReader.itemReaders(HeifMetadataReader.ALL_ITEM_READERS));

        Metadata metadata = new Metadata();
        IsoBoxContext root = HeifMetadataReader.newRoot(metadata, null);
        Mp4MetadataReader.prepare(root);
        Mp4MetadataReader.compile(readers).read(new ByteArrayInputStream(file), root);

        assertEquals("Test", metadata.getFirstDirectoryOfType(XmpDirectory.class).getXmpProperties().get("xmp:CreatorTool"));
        assertEquals(600, metadata.getFirstDirectoryOfType(Mp4Directory.class).getInt(Mp4Directory.TAG_TIME_SCALE));
        assertTrue(errors(metadata).isEmpty());
    }

    @Test
    public void testReplacedItemReaderGetsTheRawItem() throws Exception
    {
        final byte[] xmp = xmp();
        int start = itemFile(0, new int[][] {{0, xmp.length}}, null, xmp).length - xmp.length;
        byte[] file = itemFile(0, new int[][] {{start, xmp.length}}, null, xmp);
        final List<byte[]> items = new ArrayList<byte[]>();
        List<IsoItems.ItemReader> itemReaders = new ArrayList<IsoItems.ItemReader>(HeifMetadataReader.ALL_ITEM_READERS);
        assertTrue(itemReaders.remove(HeifMetadataReader.XMP_ITEM_READER));
        itemReaders.add(new IsoItems.ItemReader()
        {
            @Override
            public boolean accepts(@NotNull IsoItems.Item item)
            {
                return HeifMetadataReader.XMP_ITEM_READER.accepts(item);
            }

            @Override
            public void readItem(@NotNull IsoBoxContext file, @NotNull IsoItems.Item item, @NotNull SequentialReader data) throws IOException
            {
                items.add(data.getBytes(data.available()));
            }
        });
        Metadata metadata = new Metadata();
        HeifMetadataReader.compile(HeifMetadataReader.ALL_READERS, itemReaders)
            .read(new ByteArrayInputStream(file), HeifMetadataReader.newRoot(metadata, null));
        assertEquals(1, items.size());
        assertArrayEquals(xmp, items.get(0));
        assertNull(metadata.getFirstDirectoryOfType(XmpDirectory.class));
    }

    @Test
    public void testNullTerminatedReadOnItemDataDoesNotAllocateMaxLength() throws Exception
    {
        final byte[] content = {'o', 'k', 0, 'x'};
        int start = itemFile(0, new int[][] {{0, content.length}}, null, content).length - content.length;
        byte[] file = itemFile(0, new int[][] {{start, content.length}}, null, content);
        final List<String> strings = new ArrayList<String>();
        List<IsoItems.ItemReader> itemReaders = new ArrayList<IsoItems.ItemReader>();
        itemReaders.add(new IsoItems.ItemReader()
        {
            @Override
            public boolean accepts(@NotNull IsoItems.Item item)
            {
                return HeifMetadataReader.XMP_ITEM_READER.accepts(item);
            }

            @Override
            public void readItem(@NotNull IsoBoxContext file, @NotNull IsoItems.Item item, @NotNull SequentialReader data) throws IOException
            {
                strings.add(new String(data.getNullTerminatedBytes(Integer.MAX_VALUE, false), "ISO-8859-1"));
                strings.add(String.valueOf((char) data.getByte()));
            }
        });
        Metadata metadata = new Metadata();
        HeifMetadataReader.compile(HeifMetadataReader.ALL_READERS, itemReaders)
            .read(new ByteArrayInputStream(file), HeifMetadataReader.newRoot(metadata, null));
        assertEquals(Arrays.asList("ok", "x"), strings);
    }

    @Test
    public void testItemLocationExtentsWithoutFieldsAreNotRepeated() throws Exception
    {
        byte[] hdlr = box("hdlr", concat(new byte[8], ascii("pict"), new byte[13]));
        byte[] infe = box("infe", concat(new byte[] {2, 0, 0, 0, 0, 1, 0, 0}, ascii("mime"), new byte[1], ascii("application/rdf+xml"), new byte[1]));
        byte[] iinf = box("iinf", concat(new byte[] {0, 0, 0, 0, 0, 1}, infe));
        int items = 2000;
        // iloc version 0: no offset, length, base offset or index fields, each item with 65535 extents
        byte[] iloc = new byte[8 + items * 6];
        iloc[6] = (byte) (items >> 8);
        iloc[7] = (byte) items;
        for (int i = 0; i < items; i++) {
            int item = 8 + i * 6;
            iloc[item] = (byte) ((i + 1) >> 8);
            iloc[item + 1] = (byte) (i + 1);
            iloc[item + 4] = (byte) 0xFF;
            iloc[item + 5] = (byte) 0xFF;
        }
        byte[] meta = box("meta", concat(new byte[4], hdlr, iinf, box("iloc", iloc)));
        byte[] ftyp = box("ftyp", concat(ascii("heic"), new byte[4], ascii("mif1")));

        Metadata metadata = HeifMetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp, meta)));

        assertNotNull(metadata.getFirstDirectoryOfType(HeifDirectory.class));
    }

    @Test
    public void testMediaDataBeforeMetaIsKeptUntilMetaIsRead() throws Exception
    {
        Metadata metadata = HeifMetadataReader.readMetadata(new ByteArrayInputStream(mediaDataFirstFile(xmp())));
        assertEquals("Test", metadata.getFirstDirectoryOfType(XmpDirectory.class).getXmpProperties().get("xmp:CreatorTool"));
        for (Directory directory : metadata.getDirectories())
            assertFalse(directory.getName() + ": " + directory.getErrors(), directory.hasErrors());
    }

    @Test
    public void testMediaDataBeforeMetaAboveTheBufferLimitIsReported() throws Exception
    {
        List<IsoBoxReader> readers = new ArrayList<IsoBoxReader>(HeifMetadataReader.ALL_READERS);
        readers.add(HeifMetadataReader.itemReaders(HeifMetadataReader.ALL_ITEM_READERS));
        Metadata metadata = new Metadata();
        new IsoBoxReaders(IsoStandardLayout.INSTANCE, readers, 10)
            .read(new ByteArrayInputStream(mediaDataFirstFile(xmp())), HeifMetadataReader.newRoot(metadata, null));
        assertNull(metadata.getFirstDirectoryOfType(XmpDirectory.class));
        List<String> errors = new ArrayList<String>();
        for (String error : metadata.getFirstDirectoryOfType(HeifDirectory.class).getErrors())
            errors.add(error);
        assertEquals(errors.toString(), 1, errors.size());
        assertTrue(errors.get(0), errors.get(0).contains("not read"));
    }

    @Test
    public void testMediaDataBeforeMetaIsReadByPositionFromAFile() throws Exception
    {
        File file = File.createTempFile("item", ".heic");
        try {
            FileOutputStream out = new FileOutputStream(file);
            out.write(mediaDataFirstFile(xmp()));
            out.close();

            Metadata metadata = HeifMetadataReader.readMetadata(file);
            assertEquals("Test", metadata.getFirstDirectoryOfType(XmpDirectory.class).getXmpProperties().get("xmp:CreatorTool"));
            assertNotNull(metadata.getFirstDirectoryOfType(FileSystemDirectory.class));

            metadata = ImageMetadataReader.readMetadata(file);
            assertEquals("Test", metadata.getFirstDirectoryOfType(XmpDirectory.class).getXmpProperties().get("xmp:CreatorTool"));
            assertEquals("HEIF", metadata.getFirstDirectoryOfType(FileTypeDirectory.class).getString(FileTypeDirectory.TAG_DETECTED_FILE_TYPE_NAME));
            assertNotNull(metadata.getFirstDirectoryOfType(FileSystemDirectory.class));
            for (Directory directory : metadata.getDirectories())
                assertFalse(directory.getName() + ": " + directory.getErrors(), directory.hasErrors());
        } finally {
            assertTrue(file.delete());
        }
    }

    /** A file with one XMP item in an 'mdat' that comes before 'meta'. */
    private static byte[] mediaDataFirstFile(byte[] xmp)
    {
        byte[] ftyp = box("ftyp", concat(ascii("heic"), new byte[4], ascii("mif1")));
        byte[] withEmptyMediaData = itemFile(0, new int[][] {{ftyp.length + 8, xmp.length}}, null, new byte[0]);
        byte[] meta = Arrays.copyOfRange(withEmptyMediaData, ftyp.length, withEmptyMediaData.length - 8);
        return concat(ftyp, box("mdat", xmp), meta);
    }

    private static byte[] xmp()
    {
        return ("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
            + "<rdf:Description rdf:about=\"\" xmlns:xmp=\"http://ns.adobe.com/xap/1.0/\" xmp:CreatorTool=\"Test\"/>"
            + "</rdf:RDF></x:xmpmeta>").getBytes(StandardCharsets.UTF_8);
    }

    @Test
    public void testItemLargerThanTheLimitIsNotAssembled() throws Exception
    {
        // 70 extents that each repeat the same 1 MiB of 'idat'
        int[][] extents = new int[70][];
        Arrays.fill(extents, new int[] {0, 1024 * 1024});
        Metadata metadata = HeifMetadataReader.readMetadata(new ByteArrayInputStream(itemFile(1, extents, new byte[1024 * 1024], new byte[0])));
        assertNull(metadata.getFirstDirectoryOfType(XmpDirectory.class));
        assertEquals(Collections.singletonList("Item 1 has 73400320 bytes, more than the 67108864 byte limit for an item; not read"), errors(metadata));
    }

    @Test
    public void testExtentWithNegativeLengthIsReported() throws Exception
    {
        byte[] xmp = xmp();
        int start = itemFile(0, new long[][] {{0, 0}}, null, xmp, "").length - xmp.length;
        Metadata metadata = HeifMetadataReader.readMetadata(new ByteArrayInputStream(itemFile(0, new long[][] {{start, -1}}, null, xmp, "")));
        assertEquals(Collections.singletonList("Item 1 has an extent with an offset or length that is not valid; not read"), errors(metadata));
    }

    @Test
    public void testExtentInIdatThatOverflowsIsReported() throws Exception
    {
        Metadata metadata = HeifMetadataReader.readMetadata(new ByteArrayInputStream(itemFile(1, new long[][] {{Long.MAX_VALUE, 1}}, xmp(), new byte[0], "")));
        assertEquals(Collections.singletonList("Item 1 has an extent with an offset or length that is not valid; not read"), errors(metadata));
    }

    @Test
    public void testExtentAtTheLargestOffsetInTheFileIsReported() throws Exception
    {
        Metadata metadata = HeifMetadataReader.readMetadata(new ByteArrayInputStream(itemFile(0, new long[][] {{Long.MAX_VALUE, 0}}, null, xmp(), "")));
        List<String> errors = errors(metadata);
        assertEquals(errors.toString(), 1, errors.size());
        assertTrue(errors.toString(), errors.get(0).startsWith("1 range of data (0 bytes, from input offset " + Long.MAX_VALUE + ") not read"));
    }

    @Test
    public void testLongItemNameIsReadFromAStreamThatReportsNothingAvailable() throws Exception
    {
        byte[] xmp = xmp();
        char[] name = new char[20000];
        Arrays.fill(name, 'n');
        int start = itemFile(0, new long[][] {{0, 0}}, null, xmp, new String(name)).length - xmp.length;
        byte[] file = itemFile(0, new long[][] {{start, xmp.length}}, null, xmp, new String(name));
        Metadata metadata = HeifMetadataReader.readMetadata(new ByteArrayInputStream(file)
        {
            @Override
            public synchronized int available()
            {
                return 0;
            }
        });
        assertNotNull(errors(metadata).toString(), metadata.getFirstDirectoryOfType(XmpDirectory.class));
    }

    private static List<String> errors(Metadata metadata)
    {
        List<String> errors = new ArrayList<String>();
        for (Directory directory : metadata.getDirectories()) {
            for (String error : directory.getErrors())
                errors.add(error);
        }
        return errors;
    }

    /**
     * A file with one XMP item whose extents use {@code constructionMethod} (0: file offsets,
     * 1: offsets into {@code idat}), an optional 'idat' in 'meta' and an 'mdat' after it.
     */
    private static byte[] itemFile(int constructionMethod, int[][] extents, byte[] idat, byte[] mdat)
    {
        ByteArrayOutputStream iloc = new ByteArrayOutputStream();
        // iloc version 1: 4-byte offsets and lengths, no base offset or index, one item
        byte[] head = {1, 0, 0, 0, 0x44, 0, 0, 1, 0, 1, 0, (byte) constructionMethod, 0, 0, 0, (byte) extents.length};
        iloc.write(head, 0, head.length);
        for (int[] extent : extents) {
            byte[] bytes = concat(int32(extent[0]), int32(extent[1]));
            iloc.write(bytes, 0, bytes.length);
        }
        return itemFile(iloc.toByteArray(), idat, mdat, "");
    }

    /** As {@link #itemFile(int, int[][], byte[], byte[])}, with 8-byte offsets and lengths and an item called {@code name}. */
    private static byte[] itemFile(int constructionMethod, long[][] extents, byte[] idat, byte[] mdat, String name)
    {
        ByteArrayOutputStream iloc = new ByteArrayOutputStream();
        byte[] head = {1, 0, 0, 0, (byte) 0x88, 0, 0, 1, 0, 1, 0, (byte) constructionMethod, 0, 0, 0, (byte) extents.length};
        iloc.write(head, 0, head.length);
        for (long[] extent : extents) {
            byte[] bytes = concat(int32((int) (extent[0] >> 32)), int32((int) extent[0]), int32((int) (extent[1] >> 32)), int32((int) extent[1]));
            iloc.write(bytes, 0, bytes.length);
        }
        return itemFile(iloc.toByteArray(), idat, mdat, name);
    }

    private static byte[] itemFile(byte[] iloc, byte[] idat, byte[] mdat, String name)
    {
        byte[] hdlr = box("hdlr", concat(new byte[8], ascii("pict"), new byte[13]));
        byte[] infe = box("infe", concat(new byte[] {2, 0, 0, 0, 0, 1, 0, 0}, ascii("mime"), ascii(name), new byte[1], ascii("application/rdf+xml"), new byte[1]));
        byte[] iinf = box("iinf", concat(new byte[] {0, 0, 0, 0, 0, 1}, infe));
        byte[] meta = box("meta", concat(new byte[4], hdlr, iinf, box("iloc", iloc), idat == null ? new byte[0] : box("idat", idat)));
        byte[] ftyp = box("ftyp", concat(ascii("heic"), new byte[4], ascii("mif1")));
        return concat(ftyp, meta, box("mdat", mdat));
    }

    private static Metadata readSingleItemFile(String contentType) throws Exception
    {
        return readSingleItemFile(contentType, new byte[0], false);
    }

    private static Metadata readSingleItemFile(String contentType, byte[] prefix, boolean extendedMediaData) throws Exception
    {
        return readSingleItemFile(contentType, prefix, extendedMediaData, false);
    }

    /**
     * As above, with {@code prefix} written after 'ftyp'. If {@code extendedMediaData}, 'mdat' has
     * a 64-bit size and precedes 'meta'. If {@code extendedItemInfo}, 'infe' has a 64-bit size.
     */
    private static Metadata readSingleItemFile(String contentType, byte[] prefix, boolean extendedMediaData, boolean extendedItemInfo) throws Exception
    {
        byte[] xmp = ("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
            + "<rdf:Description rdf:about=\"\" xmlns:xmp=\"http://ns.adobe.com/xap/1.0/\" xmp:CreatorTool=\"Test\"/>"
            + "</rdf:RDF></x:xmpmeta>").getBytes(StandardCharsets.UTF_8);
        return readItemFile("mime", contentType, xmp, prefix, extendedMediaData, extendedItemInfo);
    }

    /** Reads a file whose 'meta' box describes a single item of {@code itemType}, stored in 'mdat'. */
    private static Metadata readSingleItemFile(String itemType, String contentType, byte[] payload) throws Exception
    {
        return readItemFile(itemType, contentType, payload, new byte[0], false, false);
    }

    private static Metadata readItemFile(String itemType, String contentType, byte[] payload, byte[] prefix,
                                         boolean extendedMediaData, boolean extendedItemInfo) throws Exception
    {
        // hdlr: version and flags, pre-defined, handler type, three reserved words, empty name
        byte[] hdlr = box("hdlr", concat(new byte[8], ascii("pict"), new byte[13]));
        // infe version 2: item ID 1, protection index 0, item type, empty name, content type
        byte[] infePayload = concat(new byte[] {2, 0, 0, 0, 0, 1, 0, 0}, ascii(itemType), new byte[1], ascii(contentType), new byte[1]);
        byte[] infe = extendedItemInfo
            ? concat(int32(1), ascii("infe"), int32(0), int32(16 + infePayload.length), infePayload)
            : box("infe", infePayload);
        // iinf version 0 with one entry
        byte[] iinf = box("iinf", concat(new byte[] {0, 0, 0, 0, 0, 1}, infe));

        byte[] ftyp = box("ftyp", concat(ascii("heic"), new byte[4], ascii("mif1")));
        int ilocLength = 8 + 4 + 2 + 2 + 2 + 2 + 2 + 4 + 4;
        int metaLength = 8 + 4 + hdlr.length + iinf.length + ilocLength;
        int payloadOffset = extendedMediaData
            ? ftyp.length + prefix.length + 16
            : ftyp.length + prefix.length + metaLength + 8;

        // iloc version 0: 4-byte offsets and lengths, no base offset, one item with one extent
        byte[] iloc = box("iloc", concat(new byte[] {0, 0, 0, 0, 0x44, 0, 0, 1, 0, 1, 0, 0, 0, 1}, int32(payloadOffset), int32(payload.length)));
        byte[] meta = box("meta", concat(new byte[4], hdlr, iinf, iloc));
        assertEquals(metaLength, meta.length);
        if (extendedMediaData) {
            byte[] mdat = concat(int32(1), ascii("mdat"), int32(0), int32(16 + payload.length), payload);
            return ImageMetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp, prefix, mdat, meta)));
        }
        byte[] mdat = box("mdat", payload);
        return ImageMetadataReader.readMetadata(new ByteArrayInputStream(concat(ftyp, prefix, meta, mdat)));
    }

    private static byte[] box(String type, byte[] payload)
    {
        return concat(int32(8 + payload.length), ascii(type), payload);
    }

    private static byte[] int32(int value)
    {
        return new byte[] {(byte)(value >> 24), (byte)(value >> 16), (byte)(value >> 8), (byte)value};
    }

    private static byte[] ascii(String value)
    {
        return value.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] concat(byte[]... parts)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.write(part, 0, part.length);
        }
        return out.toByteArray();
    }

    /**
     * Reads a file in which each 'ipco' box is nested within the previous one. Every box is
     * individually well formed, so only the nesting depth is abnormal.
     */
    private static HeifDirectory readNestedContainers(int count) throws Exception
    {
        byte[] bytes = new byte[FTYP_LENGTH + count * 8];

        writeBoxHeader(bytes, 0, FTYP_LENGTH, "ftyp");
        writeString(bytes, 8, "heic");
        writeString(bytes, 16, "mif1");

        for (int i = 0; i < count; i++) {
            writeBoxHeader(bytes, FTYP_LENGTH + i * 8, (count - i) * 8, "ipco");
        }

        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        HeifDirectory directory = metadata.getFirstDirectoryOfType(HeifDirectory.class);
        assertNotNull(directory);
        return directory;
    }

    private static boolean containsError(Directory directory, String message)
    {
        for (String error : directory.getErrors()) {
            if (error.equals(message))
                return true;
        }
        return false;
    }

    private static void writeBoxHeader(byte[] bytes, int offset, long size, String type)
    {
        bytes[offset] = (byte)(size >> 24);
        bytes[offset + 1] = (byte)(size >> 16);
        bytes[offset + 2] = (byte)(size >> 8);
        bytes[offset + 3] = (byte)size;
        writeString(bytes, offset + 4, type);
    }

    private static void writeString(byte[] bytes, int offset, String value)
    {
        for (int i = 0; i < value.length(); i++) {
            bytes[offset + i] = (byte)value.charAt(i);
        }
    }
}
