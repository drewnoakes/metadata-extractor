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

package com.drew.metadata.photoshop;

import com.drew.lang.StreamReader;
import com.drew.lang.SequentialByteArrayReader;
import com.drew.lang.annotations.NotNull;
import com.drew.metadata.Metadata;
import com.drew.metadata.iptc.IptcDirectory;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * @author Drew Noakes https://drewnoakes.com
 */
public class PsdReaderTest
{
    @NotNull
    public static PsdHeaderDirectory processBytes(@NotNull String file) throws Exception
    {
        Metadata metadata = new Metadata();
        InputStream stream = new FileInputStream(new File(file));
        try {
            new PsdReader().extract(new StreamReader(stream), metadata);
        } catch (Exception e) {
            stream.close();
            throw e;
        }

        PsdHeaderDirectory directory = metadata.getFirstDirectoryOfType(PsdHeaderDirectory.class);
        assertNotNull(directory);
        return directory;
    }

    @Test
    public void test8x8x8bitGrayscale() throws Exception
    {
        PsdHeaderDirectory directory = processBytes("Tests/Data/8x4x8bit-Grayscale.psd");

        assertEquals(8, directory.getInt(PsdHeaderDirectory.TAG_IMAGE_WIDTH));
        assertEquals(4, directory.getInt(PsdHeaderDirectory.TAG_IMAGE_HEIGHT));
        assertEquals(8, directory.getInt(PsdHeaderDirectory.TAG_BITS_PER_CHANNEL));
        assertEquals(1, directory.getInt(PsdHeaderDirectory.TAG_CHANNEL_COUNT));
        assertEquals(1, directory.getInt(PsdHeaderDirectory.TAG_COLOR_MODE)); // 1 = grayscale
    }

    @Test
    public void test10x12x16bitCMYK() throws Exception
    {
        PsdHeaderDirectory directory = processBytes("Tests/Data/10x12x16bit-CMYK.psd");

        assertEquals(10, directory.getInt(PsdHeaderDirectory.TAG_IMAGE_WIDTH));
        assertEquals(12, directory.getInt(PsdHeaderDirectory.TAG_IMAGE_HEIGHT));
        assertEquals(16, directory.getInt(PsdHeaderDirectory.TAG_BITS_PER_CHANNEL));
        assertEquals(4, directory.getInt(PsdHeaderDirectory.TAG_CHANNEL_COUNT));
        assertEquals(4, directory.getInt(PsdHeaderDirectory.TAG_COLOR_MODE)); // 4 = CMYK
    }

    @Test
    public void testPhotoshopResourcesArePeerRootsAcrossTwoReads() throws Exception
    {
        Metadata metadata = new Metadata();
        for (int i = 0; i < 2; i++) {
            // One IPTC caption inside an image resource block; no image pixels are needed.
            byte[] iptc = new byte[] { 0x1c, 2, 120, 0, 1, (byte)('A' + i) };
            ByteArrayOutputStream resources = new ByteArrayOutputStream();
            DataOutputStream resource = new DataOutputStream(resources);
            resource.writeBytes("8BIM");
            resource.writeShort(PhotoshopDirectory.TAG_IPTC);
            resource.writeShort(0); // empty, padded Pascal name
            resource.writeInt(iptc.length);
            resource.write(iptc);
            new PsdReader().extract(new SequentialByteArrayReader(psd(resources.toByteArray(), 8 + i)), metadata);
        }

        List<PsdHeaderDirectory> headers = new ArrayList<PsdHeaderDirectory>(metadata.getDirectoriesOfType(PsdHeaderDirectory.class));
        List<PhotoshopDirectory> photoshop = new ArrayList<PhotoshopDirectory>(metadata.getDirectoriesOfType(PhotoshopDirectory.class));
        List<IptcDirectory> iptc = new ArrayList<IptcDirectory>(metadata.getDirectoriesOfType(IptcDirectory.class));
        assertEquals(6, metadata.getDirectoryCount());
        assertEquals(2, headers.size());
        assertEquals(2, photoshop.size());
        assertEquals(2, iptc.size());
        for (int i = 0; i < 2; i++) {
            assertNull(headers.get(i).getParent());
            assertEquals(8 + i, headers.get(i).getInt(PsdHeaderDirectory.TAG_IMAGE_WIDTH));
            assertNull(photoshop.get(i).getParent());
            assertSame(photoshop.get(i), iptc.get(i).getParent());
            assertEquals(String.valueOf((char)('A' + i)), iptc.get(i).getString(IptcDirectory.TAG_CAPTION));
        }
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testMalformedImageResourcesRemainPeerOfHeader() throws Exception
    {
        Metadata metadata = new Metadata();
        new PsdReader().extract(new SequentialByteArrayReader(psd(new byte[] { '8', 'B' }, 8)), metadata);

        PsdHeaderDirectory header = metadata.getFirstDirectoryOfType(PsdHeaderDirectory.class);
        PhotoshopDirectory photoshop = metadata.getFirstDirectoryOfType(PhotoshopDirectory.class);
        assertNotNull(header);
        assertNotNull(photoshop);
        assertEquals(2, metadata.getDirectoryCount());
        assertNull(header.getParent());
        assertNull(photoshop.getParent());
        assertTrue(photoshop.hasErrors());
        assertFalse(header.hasErrors());
        assertEquals(8, header.getInt(PsdHeaderDirectory.TAG_IMAGE_WIDTH));
    }

    private static byte[] psd(byte[] resources, int width) throws Exception
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeBytes("8BPS");
        out.writeShort(1);
        out.write(new byte[6]);
        out.writeShort(3);
        out.writeInt(4);
        out.writeInt(width);
        out.writeShort(8);
        out.writeShort(3);
        out.writeInt(0); // no colour mode data
        out.writeInt(resources.length);
        out.write(resources);
        return bytes.toByteArray();
    }
}
