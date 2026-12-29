/*
 * Copyright 2002-2026 Drew Noakes and contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 */
package com.drew.imaging;

import com.drew.imaging.mp4.Mp4Reader;
import com.drew.imaging.quicktime.QuickTimeReader;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.mov.QuickTimeAtomHandler;
import com.drew.metadata.mov.QuickTimeDirectory;
import com.drew.metadata.mp4.Mp4BoxHandler;
import com.drew.metadata.mp4.Mp4Directory;
import com.drew.metadata.mp4.media.Mp4UuidBoxDirectory;
import com.drew.metadata.xmp.XmpDirectory;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class ContainerDirectoryHierarchyTest
{
    @Test
    public void testQuickTimeHandlersUseTheirOwnContainer() throws Exception
    {
        for (String type : new String[] {"soun", "vide", "tmcd", "text", "sbtl", "musi", "mdir", "mdta"}) {
            Metadata metadata = new Metadata();
            for (int i = 0; i < 2; i++) {
                QuickTimeAtomHandler handler = new QuickTimeAtomHandler(metadata);
                QuickTimeReader.extract(new ByteArrayInputStream(track(type)), handler);
            }
            List<Directory> directories = directories(metadata);
            assertEquals(type, 4, directories.size());
            assertNull(directories.get(0).getParent());
            assertNull(directories.get(2).getParent());
            assertSame(type, directories.get(0), directories.get(1).getParent());
            assertSame(type, directories.get(2), directories.get(3).getParent());
        }
    }

    @Test
    public void testMp4HandlersUseTheirOwnContainer() throws Exception
    {
        for (String type : new String[] {"soun", "vide", "hint", "text", "meta"}) {
            Metadata metadata = new Metadata();
            for (int i = 0; i < 2; i++)
                Mp4Reader.extract(new ByteArrayInputStream(track(type)), new Mp4BoxHandler(metadata));
            List<Directory> directories = directories(metadata);
            assertEquals(type, 4, directories.size());
            assertNull(directories.get(0).getParent());
            assertNull(directories.get(2).getParent());
            assertSame(type, directories.get(0), directories.get(1).getParent());
            assertSame(type, directories.get(2), directories.get(3).getParent());
        }
    }

    @Test
    public void testSiblingTracksAreNotParentsOfEachOther() throws Exception
    {
        byte[] bytes = join(track("vide"), track("soun"));
        Metadata metadata = new Metadata();
        QuickTimeReader.extract(new ByteArrayInputStream(bytes), new QuickTimeAtomHandler(metadata));
        List<Directory> directories = directories(metadata);
        assertEquals(3, directories.size());
        assertSame(directories.get(0), directories.get(1).getParent());
        assertSame(directories.get(0), directories.get(2).getParent());

        metadata = new Metadata();
        Mp4Reader.extract(new ByteArrayInputStream(bytes), new Mp4BoxHandler(metadata));
        directories = directories(metadata);
        assertEquals(3, directories.size());
        assertSame(directories.get(0), directories.get(1).getParent());
        assertSame(directories.get(0), directories.get(2).getParent());
    }

    @Test
    public void testUnknownHandlersDoNotCreateSelfParents() throws Exception
    {
        Metadata metadata = new Metadata();
        QuickTimeReader.extract(new ByteArrayInputStream(track("none")), new QuickTimeAtomHandler(metadata));
        Mp4Reader.extract(new ByteArrayInputStream(track("none")), new Mp4BoxHandler(metadata));
        assertEquals(2, metadata.getDirectoryCount());
        assertNull(metadata.getFirstDirectoryOfType(QuickTimeDirectory.class).getParent());
        assertNull(metadata.getFirstDirectoryOfType(Mp4Directory.class).getParent());
    }

    @Test
    public void testMp4UuidRetainsNestedXmpParent() throws Exception
    {
        byte[] uuid = new byte[] {
            (byte)0xbe, 0x7a, (byte)0xcf, (byte)0xcb, (byte)0x97, (byte)0xa9, 0x42, (byte)0xe8,
            (byte)0x9c, 0x71, (byte)0x99, (byte)0x94, (byte)0x91, (byte)0xe3, (byte)0xaf, (byte)0xac
        };
        byte[] xmp = ("<x:xmpmeta xmlns:x='adobe:ns:meta/'><rdf:RDF xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#'>"
            + "<rdf:Description rdf:about='' xmlns:xmp='http://ns.adobe.com/xap/1.0/' xmp:Rating='3'/>"
            + "</rdf:RDF></x:xmpmeta>").getBytes(StandardCharsets.UTF_8);
        Metadata metadata = new Metadata();
        metadata.addDirectory(new Mp4Directory());
        Mp4Reader.extract(new ByteArrayInputStream(box("uuid", join(uuid, xmp))), new Mp4BoxHandler(metadata));
        List<Directory> directories = directories(metadata);
        assertEquals(4, directories.size());
        Mp4UuidBoxDirectory uuidDirectory = metadata.getFirstDirectoryOfType(Mp4UuidBoxDirectory.class);
        XmpDirectory xmpDirectory = metadata.getFirstDirectoryOfType(XmpDirectory.class);
        assertSame(directories.get(1), uuidDirectory.getParent());
        assertSame(uuidDirectory, xmpDirectory.getParent());
        assertEquals("3", xmpDirectory.getXmpProperties().get("xmp:Rating"));
    }

    private static byte[] track(String type) throws Exception
    {
        byte[] payload = join(new byte[8], type.getBytes(StandardCharsets.US_ASCII), new byte[13]);
        return box("moov", box("trak", box("mdia", box("hdlr", payload))));
    }

    private static byte[] box(String type, byte[] payload) throws Exception
    {
        return join(ByteBuffer.allocate(8).putInt(payload.length + 8).put(type.getBytes(StandardCharsets.US_ASCII)).array(), payload);
    }

    private static byte[] join(byte[]... parts) throws Exception
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts)
            out.write(part);
        return out.toByteArray();
    }

    private static List<Directory> directories(Metadata metadata)
    {
        List<Directory> result = new ArrayList<Directory>();
        for (Directory directory : metadata.getDirectories())
            result.add(directory);
        return result;
    }
}
