/*
 * Copyright 2002-2026 Drew Noakes and contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 */
package com.drew.metadata.exif;

import com.drew.imaging.tiff.TiffReaderContext;
import com.drew.lang.ByteArrayReader;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.makernotes.KodakMakernoteDirectory;
import com.drew.metadata.exif.makernotes.ReconyxHyperFireMakernoteDirectory;
import com.drew.metadata.exif.makernotes.ReconyxHyperFire2MakernoteDirectory;
import com.drew.metadata.exif.makernotes.ReconyxUltraFireMakernoteDirectory;
import com.drew.metadata.iptc.IptcDirectory;
import com.drew.metadata.jpeg.JpegDirectory;
import com.drew.metadata.photoshop.PhotoshopDirectory;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class ExifTiffHandlerTest
{
    @Test
    public void testKodakParentIsCurrentExifSubIfd() throws Exception
    {
        byte[] note = new byte[116];
        System.arraycopy("KDK".getBytes(StandardCharsets.US_ASCII), 0, note, 0, 3);
        assertMakerNoteParents(note, KodakMakernoteDirectory.class, KodakMakernoteDirectory.TAG_IMAGE_WIDTH, 20, false);
    }

    @Test
    public void testKodakInfoMakernoteIsBigEndian() throws Exception
    {
        assertKodakValues("KDK INFO", ByteOrder.BIG_ENDIAN);
    }

    @Test
    public void testOtherKodakMakernotesAreLittleEndian() throws Exception
    {
        assertKodakValues("KDK0100\0", ByteOrder.LITTLE_ENDIAN);
        assertKodakValues("KDK\0\0\0\0\0", ByteOrder.LITTLE_ENDIAN);
    }

    @Test
    public void testReconyxHyperFireParentIsCurrentExifSubIfd() throws Exception
    {
        byte[] note = new byte[130];
        ByteBuffer.wrap(note).putShort((short)ReconyxHyperFireMakernoteDirectory.MAKERNOTE_VERSION);
        setReconyxDate(note, ReconyxHyperFireMakernoteDirectory.TAG_DATE_TIME_ORIGINAL);
        assertMakerNoteParents(note, ReconyxHyperFireMakernoteDirectory.class, ReconyxHyperFireMakernoteDirectory.TAG_MOON_PHASE, 36, false);
    }

    @Test
    public void testReconyxUltraFireParentIsCurrentExifSubIfd() throws Exception
    {
        byte[] note = new byte[100];
        System.arraycopy("RECONYXUF".getBytes(StandardCharsets.US_ASCII), 0, note, 0, 9);
        assertMakerNoteParents(note, ReconyxUltraFireMakernoteDirectory.class, ReconyxUltraFireMakernoteDirectory.TAG_FLASH, 72, true);
    }

    @Test
    public void testReconyxHyperFire2ParentIsCurrentExifSubIfd() throws Exception
    {
        byte[] note = new byte[154];
        System.arraycopy("RECONYXH2".getBytes(StandardCharsets.US_ASCII), 0, note, 0, 9);
        setReconyxDate(note, ReconyxHyperFire2MakernoteDirectory.TAG_DATE_TIME_ORIGINAL);
        assertMakerNoteParents(note, ReconyxHyperFire2MakernoteDirectory.class, ReconyxHyperFire2MakernoteDirectory.TAG_MOON_PHASE, 76, false);
    }

    @Test
    public void testTruncatedKodakDirectoryRetainsCurrentExifSubIfdParent() throws Exception
    {
        Metadata metadata = new Metadata();
        ExifTiffHandler handler = new ExifTiffHandler(metadata, null, 0);
        handler.setTiffMarker(42);
        assertTrue(handler.tryEnterSubIfd(ExifIFD0Directory.TAG_EXIF_SUB_IFD_OFFSET));
        byte[] note = "KDK INFO".getBytes(StandardCharsets.US_ASCII);

        assertTrue(handler.customProcessTag(new TiffReaderContext(), 0, 0, new ByteArrayReader(note),
            ExifSubIFDDirectory.TAG_MAKERNOTE, note.length));

        ExifIFD0Directory root = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
        ExifSubIFDDirectory subIfd = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
        KodakMakernoteDirectory kodak = metadata.getFirstDirectoryOfType(KodakMakernoteDirectory.class);
        assertNotNull(root);
        assertNotNull(subIfd);
        assertNotNull(kodak);
        assertEquals(3, metadata.getDirectoryCount());
        assertNull(root.getParent());
        assertSame(root, subIfd.getParent());
        assertSame(subIfd, kodak.getParent());
        assertTrue(kodak.hasErrors());
        assertTrue(kodak.getErrors().iterator().next().startsWith("Error processing Kodak makernote data:"));
        assertEquals(0, kodak.getTagCount());
    }

    @Test
    public void testPanasonicEmbeddedJpegOnlyReparentsRootsAcrossTwoReads() throws Exception
    {
        Metadata metadata = new Metadata();
        for (int i = 0; i < 2; i++) {
            ExifTiffHandler handler = new ExifTiffHandler(metadata, null, 0);
            handler.setTiffMarker(0x55);
            byte[] jpeg = jpegMetadata(i, false);
            assertTrue(handler.customProcessTag(new TiffReaderContext(), 0, 0, new ByteArrayReader(jpeg),
                PanasonicRawIFD0Directory.TagJpgFromRaw, jpeg.length));
        }

        List<PanasonicRawIFD0Directory> roots = directories(metadata, PanasonicRawIFD0Directory.class);
        List<JpegDirectory> jpeg = directories(metadata, JpegDirectory.class);
        List<PhotoshopDirectory> photoshop = directories(metadata, PhotoshopDirectory.class);
        List<IptcDirectory> iptc = directories(metadata, IptcDirectory.class);
        List<ExifIFD0Directory> ifds = directories(metadata, ExifIFD0Directory.class);
        List<ExifSubIFDDirectory> subIfds = directories(metadata, ExifSubIFDDirectory.class);
        assertEquals(12, metadata.getDirectoryCount());
        assertEquals(2, roots.size());
        assertEquals(2, jpeg.size());
        assertEquals(2, photoshop.size());
        assertEquals(2, iptc.size());
        assertEquals(2, ifds.size());
        assertEquals(2, subIfds.size());
        for (int i = 0; i < 2; i++) {
            assertNull(roots.get(i).getParent());
            assertSame(roots.get(i), jpeg.get(i).getParent());
            assertEquals(8 + i, jpeg.get(i).getInt(JpegDirectory.TAG_IMAGE_WIDTH));
            assertSame(roots.get(i), photoshop.get(i).getParent());
            assertSame(photoshop.get(i), iptc.get(i).getParent());
            assertEquals(String.valueOf((char)('A' + i)), iptc.get(i).getString(IptcDirectory.TAG_CAPTION));
            assertSame(roots.get(i), ifds.get(i).getParent());
            assertSame(ifds.get(i), subIfds.get(i).getParent());
            assertEquals(100 + i, subIfds.get(i).getInt(ExifSubIFDDirectory.TAG_ISO_EQUIVALENT));
        }
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testPanasonicEmbeddedJpegErrorDirectoriesRetainParents() throws Exception
    {
        Metadata metadata = new Metadata();
        ExifTiffHandler handler = new ExifTiffHandler(metadata, null, 0);
        handler.setTiffMarker(0x55);
        byte[] bytes = jpegMetadata(0, true);
        assertTrue(handler.customProcessTag(new TiffReaderContext(), 0, 0, new ByteArrayReader(bytes),
            PanasonicRawIFD0Directory.TagJpgFromRaw, bytes.length));

        PanasonicRawIFD0Directory root = metadata.getFirstDirectoryOfType(PanasonicRawIFD0Directory.class);
        JpegDirectory jpeg = metadata.getFirstDirectoryOfType(JpegDirectory.class);
        PhotoshopDirectory photoshop = metadata.getFirstDirectoryOfType(PhotoshopDirectory.class);
        ExifIFD0Directory ifd = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
        ExifSubIFDDirectory subIfd = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
        assertNotNull(root);
        assertNotNull(jpeg);
        assertNotNull(photoshop);
        assertNotNull(ifd);
        assertNotNull(subIfd);
        assertEquals(5, metadata.getDirectoryCount());
        assertNull(root.getParent());
        assertFalse(root.hasErrors());
        assertSame(root, jpeg.getParent());
        assertTrue(jpeg.hasErrors());
        assertSame(root, photoshop.getParent());
        assertTrue(photoshop.hasErrors());
        assertSame(root, ifd.getParent());
        assertSame(ifd, subIfd.getParent());
        assertEquals(100, subIfd.getInt(ExifSubIFDDirectory.TAG_ISO_EQUIVALENT));
    }

    private static <T extends Directory> void assertMakerNoteParents(byte[] note, Class<T> type, int tag, int valueOffset, boolean byteValue) throws Exception
    {
        Metadata metadata = new Metadata();
        for (int i = 0; i < 2; i++) {
            ExifTiffHandler handler = new ExifTiffHandler(metadata, null, 0);
            handler.setTiffMarker(42);
            assertTrue(handler.tryEnterSubIfd(ExifIFD0Directory.TAG_EXIF_SUB_IFD_OFFSET));
            if (byteValue)
                note[valueOffset] = (byte)(7 + i);
            else
                ByteBuffer.wrap(note).order(type == KodakMakernoteDirectory.class ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN)
                    .putShort(valueOffset, (short)(7 + i));
            // A non-zero data offset also guards against reading the maker-note signature at offset zero.
            byte[] buffer = new byte[5 + note.length];
            System.arraycopy(note, 0, buffer, 5, note.length);
            assertTrue(handler.customProcessTag(new TiffReaderContext(), 5, 0, new ByteArrayReader(buffer),
                ExifSubIFDDirectory.TAG_MAKERNOTE, note.length));
        }

        List<ExifIFD0Directory> roots = directories(metadata, ExifIFD0Directory.class);
        List<ExifSubIFDDirectory> subIfds = directories(metadata, ExifSubIFDDirectory.class);
        List<T> notes = directories(metadata, type);
        assertEquals(6, metadata.getDirectoryCount());
        assertEquals(2, roots.size());
        assertEquals(2, subIfds.size());
        assertEquals(2, notes.size());
        for (int i = 0; i < 2; i++) {
            assertNull(roots.get(i).getParent());
            assertSame(roots.get(i), subIfds.get(i).getParent());
            assertSame(subIfds.get(i), notes.get(i).getParent());
            assertEquals(7 + i, notes.get(i).getInt(tag));
        }
        assertFalse(metadata.hasErrors());
    }

    private static void assertKodakValues(String signature, ByteOrder byteOrder) throws Exception
    {
        ByteBuffer note = ByteBuffer.allocate(116).order(byteOrder);
        note.put(signature.getBytes(StandardCharsets.US_ASCII));
        // Values begin after the eight byte signature
        note.putShort(8 + KodakMakernoteDirectory.TAG_IMAGE_WIDTH, (short)2448);
        note.putShort(8 + KodakMakernoteDirectory.TAG_YEAR_CREATED, (short)2002);
        note.putInt(8 + KodakMakernoteDirectory.TAG_EXPOSURE_TIME, 464);
        note.putShort(8 + KodakMakernoteDirectory.TAG_COLOR_MODE, (short)0x20);

        // The byte order of the containing TIFF data must neither matter nor change
        for (boolean isMotorolaByteOrder : new boolean[] { true, false }) {
            Metadata metadata = new Metadata();
            ExifTiffHandler handler = new ExifTiffHandler(metadata, null, 0);
            handler.setTiffMarker(42);
            assertTrue(handler.tryEnterSubIfd(ExifIFD0Directory.TAG_EXIF_SUB_IFD_OFFSET));
            ByteArrayReader reader = new ByteArrayReader(note.array());
            reader.setMotorolaByteOrder(isMotorolaByteOrder);
            assertTrue(handler.customProcessTag(new TiffReaderContext(), 0, 0, reader,
                ExifSubIFDDirectory.TAG_MAKERNOTE, note.capacity()));

            KodakMakernoteDirectory directory = metadata.getFirstDirectoryOfType(KodakMakernoteDirectory.class);
            assertNotNull(directory);
            assertFalse(directory.hasErrors());
            assertEquals(2448, directory.getInt(KodakMakernoteDirectory.TAG_IMAGE_WIDTH));
            assertEquals(2002, directory.getInt(KodakMakernoteDirectory.TAG_YEAR_CREATED));
            assertEquals(464, directory.getLong(KodakMakernoteDirectory.TAG_EXPOSURE_TIME));
            assertEquals("Saturated Color", directory.getDescription(KodakMakernoteDirectory.TAG_COLOR_MODE));
            assertEquals(isMotorolaByteOrder, reader.isMotorolaByteOrder());
        }
    }

    private static void setReconyxDate(byte[] note, int offset)
    {
        ByteBuffer buffer = ByteBuffer.wrap(note);
        buffer.position(offset);
        buffer.putShort((short)5).putShort((short)4).putShort((short)3);
        buffer.putShort((short)1).putShort((short)2).putShort((short)2026);
    }

    private static <T extends Directory> List<T> directories(Metadata metadata, Class<T> type)
    {
        return new ArrayList<T>(metadata.getDirectoriesOfType(type));
    }

    private static byte[] jpegMetadata(int index, boolean malformed) throws Exception
    {
        // Only metadata segments are constructed, ending at SOS; there is no encoded image.
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(0xffd8);
        writeSegment(out, 0xc0, malformed ? new byte[] { 8 } : new byte[] { 8, 0, 4, 0, (byte)(8 + index), 1, 1, 0x11, 0 });

        ByteBuffer exif = ByteBuffer.allocate(50);
        exif.put(new byte[] { 'E', 'x', 'i', 'f', 0, 0 });
        exif.putShort((short)0x4d4d).putShort((short)42).putInt(8);
        exif.putShort((short)1).putShort((short)0x8769).putShort((short)4).putInt(1).putInt(26).putInt(0);
        exif.putShort((short)1).putShort((short)0x8827).putShort((short)3).putInt(1).putShort((short)(100 + index)).putShort((short)0).putInt(0);
        writeSegment(out, 0xe1, exif.array());

        ByteArrayOutputStream resources = new ByteArrayOutputStream();
        DataOutputStream resource = new DataOutputStream(resources);
        resource.writeBytes("Photoshop 3.0");
        resource.writeByte(0);
        if (malformed) {
            resource.writeBytes("8B");
        } else {
            resource.writeBytes("8BIM");
            resource.writeShort(PhotoshopDirectory.TAG_IPTC);
            resource.writeShort(0);
            resource.writeInt(6);
            resource.write(new byte[] { 0x1c, 2, 120, 0, 1, (byte)('A' + index) });
        }
        writeSegment(out, 0xed, resources.toByteArray());
        out.writeShort(0xffda);
        return bytes.toByteArray();
    }

    private static void writeSegment(DataOutputStream out, int marker, byte[] data) throws Exception
    {
        out.writeByte(0xff);
        out.writeByte(marker);
        out.writeShort(data.length + 2);
        out.write(data);
    }
}
