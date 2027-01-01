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
 *    https://drewnoakes.com/code/exif/
 *    https://github.com/drewnoakes/metadata-extractor
 */
package com.drew.metadata.exif;

import com.drew.lang.ByteArrayReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.makernotes.CanonMakernoteDirectory;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import static com.drew.imaging.tiff.TiffDataFormat.*;
import static com.drew.metadata.exif.makernotes.CanonMakernoteDirectory.TAG_CANON_FIRMWARE_VERSION;
import static com.drew.metadata.exif.makernotes.CanonMakernoteDirectory.TAG_CANON_IMAGE_TYPE;
import static org.junit.Assert.*;

/**
 * Tests detection and correction of incorrect makernote offsets.
 *
 * Some cameras write makernote tag value offsets relative to the makernote's own start
 * position rather than the TIFF header. The {@link ExifTiffHandler} attempts to detect
 * this situation and adjusts the base offset accordingly.
 */
public class MakernoteOffsetCorrectionTest
{
    private static final int TIFF_HEADER_OFFSET = 6;
    private static final int MAKERNOTE_OFFSET = 70;

    // Leaves the buffer positioned at the first makernote entry. Pointers to follower IFDs remain zero.
    private static ByteBuffer buildCanonExif(int length, int makernoteOffset, int entryCount)
    {
        ByteBuffer buf = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        putAscii(buf, 0, "Exif\0\0II");
        buf.putShort((short) 42).putInt(8);

        buf.putShort((short) 2);
        putEntry(buf, ExifIFD0Directory.TAG_MAKE, CODE_STRING, 6, 44 - TIFF_HEADER_OFFSET);
        putEntry(buf, ExifIFD0Directory.TAG_EXIF_SUB_IFD_OFFSET, CODE_INT32_U, 1, 52 - TIFF_HEADER_OFFSET);
        putAscii(buf, 44, "Canon\0");

        buf.position(52);
        buf.putShort((short) 1);
        putEntry(buf, ExifSubIFDDirectory.TAG_MAKERNOTE, CODE_UNDEFINED, length - makernoteOffset, makernoteOffset - TIFF_HEADER_OFFSET);

        buf.position(makernoteOffset);
        buf.putShort((short) entryCount);
        return buf;
    }

    private static void putEntry(ByteBuffer buf, int tag, int format, int count, int value)
    {
        buf.putShort((short) tag).putShort((short) format).putInt(count).putInt(value);
    }

    private static void putAscii(ByteBuffer buf, int offset, String value)
    {
        buf.position(offset);
        buf.put(value.getBytes(StandardCharsets.US_ASCII));
    }

    private static CanonMakernoteDirectory readMakernote(ByteBuffer buf)
    {
        Metadata metadata = new Metadata();
        new ExifReader().extract(new ByteArrayReader(buf.array()), metadata, TIFF_HEADER_OFFSET);
        CanonMakernoteDirectory canon = metadata.getFirstDirectoryOfType(CanonMakernoteDirectory.class);
        assertNotNull(canon);
        return canon;
    }

    private static boolean hasOffsetWarning(CanonMakernoteDirectory canon)
    {
        for (String error : canon.getErrors()) {
            if (error.startsWith("Possibly incorrect makernote offsets"))
                return true;
        }
        return false;
    }

    private static CanonMakernoteDirectory readTwoStringMakernote(int length, int ifdOffset, int base, int imageOffset, int firmwareOffset)
    {
        ByteBuffer buf = buildCanonExif(length, ifdOffset, 2);
        putEntry(buf, TAG_CANON_IMAGE_TYPE, CODE_STRING, 20, imageOffset - base);
        putEntry(buf, TAG_CANON_FIRMWARE_VERSION, CODE_STRING, 16, firmwareOffset - base);
        putAscii(buf, imageOffset, "Canon EOS 5D");
        putAscii(buf, firmwareOffset, "Firmware 1.0.0");
        return readMakernote(buf);
    }

    @Test
    public void testCorrectOffsetsAreAcceptedWithoutWarning()
    {
        CanonMakernoteDirectory canon = readTwoStringMakernote(136, MAKERNOTE_OFFSET, TIFF_HEADER_OFFSET, 100, 120);
        assertFalse(canon.hasErrors());
        assertEquals("Canon EOS 5D", canon.getString(TAG_CANON_IMAGE_TYPE));
        assertEquals("Firmware 1.0.0", canon.getString(TAG_CANON_FIRMWARE_VERSION));
    }

    @Test
    public void testIncorrectOffsetsAreDetectedAndCorrected()
    {
        CanonMakernoteDirectory canon = readTwoStringMakernote(136, MAKERNOTE_OFFSET, MAKERNOTE_OFFSET, 100, 120);
        assertTrue("Expected offset correction warning", hasOffsetWarning(canon));
        assertEquals("Canon EOS 5D", canon.getString(TAG_CANON_IMAGE_TYPE));
        assertEquals("Firmware 1.0.0", canon.getString(TAG_CANON_FIRMWARE_VERSION));
    }

    @Test
    public void testExternalValueAfterThirtyInlineEntries()
    {
        int entryCount = 31;
        int imageOffset = MAKERNOTE_OFFSET + 2 + 12 * entryCount + 4;
        ByteBuffer buf = buildCanonExif(imageOffset + 20, MAKERNOTE_OFFSET, entryCount);
        for (int i = 0; i < entryCount - 1; i++)
            putEntry(buf, 0xF000 + i, CODE_INT32_U, 1, i);
        putEntry(buf, TAG_CANON_IMAGE_TYPE, CODE_STRING, 20, imageOffset - MAKERNOTE_OFFSET);
        putAscii(buf, imageOffset, "Canon EOS 5D");

        CanonMakernoteDirectory canon = readMakernote(buf);
        assertEquals("Canon EOS 5D", canon.getString(TAG_CANON_IMAGE_TYPE));
        assertTrue("Expected offset correction warning", hasOffsetWarning(canon));
    }

    @Test
    public void testOutOfBoundsEntryDoesNotInfluenceBase()
    {
        // The valid value fits under either base; the impossible entry must not decide between them.
        ByteBuffer buf = buildCanonExif(200, MAKERNOTE_OFFSET, 2);
        putEntry(buf, TAG_CANON_IMAGE_TYPE, CODE_STRING, 20, 100 - TIFF_HEADER_OFFSET);
        putEntry(buf, TAG_CANON_FIRMWARE_VERSION, CODE_STRING, 1000, 0);
        putAscii(buf, 100, "Canon EOS 5D");

        CanonMakernoteDirectory canon = readMakernote(buf);
        assertEquals("Canon EOS 5D", canon.getString(TAG_CANON_IMAGE_TYPE));
        assertFalse("Unexpected offset correction warning", hasOffsetWarning(canon));
        assertTrue("Expected a TIFF error for the impossible entry", canon.hasErrors());
    }

    @Test
    public void testKeepsTiffBaseWhenCorrectionWouldLoseAValueBeforeTheIfd()
    {
        // Rebasing sends the two values to 274 and 294. The first fits, but the second overruns the buffer.
        CanonMakernoteDirectory canon = readTwoStringMakernote(300, 200, TIFF_HEADER_OFFSET, 80, 100);
        assertEquals("Canon EOS 5D", canon.getString(TAG_CANON_IMAGE_TYPE));
        assertEquals("Firmware 1.0.0", canon.getString(TAG_CANON_FIRMWARE_VERSION));
        assertFalse(canon.hasErrors());
    }
}
