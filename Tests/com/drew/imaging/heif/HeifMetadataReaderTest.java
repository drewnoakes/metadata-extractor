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
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.heif.HeifDirectory;
import com.drew.metadata.icc.IccDirectory;
import com.drew.metadata.xmp.XmpDirectory;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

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
    public void testDeeplyNestedBoxesReportErrorRatherThanOverflowingStack() throws Exception
    {
        HeifDirectory directory = readNestedContainers(10000);

        assertTrue(containsError(directory, "Box nesting too deep."));
    }

    @Test
    public void testNestingLimit() throws Exception
    {
        HeifDirectory directory = readNestedContainers(100);
        assertFalse(containsError(directory, "Box nesting too deep."));
        assertEquals("heic", directory.getString(HeifDirectory.TAG_MAJOR_BRAND));

        assertTrue(containsError(readNestedContainers(101), "Box nesting too deep."));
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
