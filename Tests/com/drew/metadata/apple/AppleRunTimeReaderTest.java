package com.drew.metadata.apple;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

import org.junit.Test;

import com.drew.lang.Charsets;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.makernotes.AppleMakernoteDirectory;
import com.drew.metadata.exif.makernotes.AppleRunTimeMakernoteDirectory;

public class AppleRunTimeReaderTest
{
    private static final byte[] FLAGS = string("flags");
    private static final byte[] VALUE = string("value");
    private static final byte[] EPOCH = string("epoch");
    private static final byte[] TIMESCALE = string("timescale");
    private static final byte[] ONE = {0x10, 1};
    private static final byte[] ZERO = {0x10, 0};

    @Test
    public void readsIntegersOfAnyWidth() throws Exception
    {
        byte[] value = {0x13, 0, 0, 0, 0, 0, 0, 0x30, 0x39};
        byte[] timescale = {0x11, 0x02, 0x58};
        byte[] dict = {(byte)0xd4, 1, 2, 3, 4, 5, 6, 7, 8};
        Metadata metadata = new Metadata();
        AppleMakernoteDirectory parent = extract(metadata, dict, FLAGS, VALUE, EPOCH, TIMESCALE, ONE, value, ZERO, timescale);

        assertFalse(parent.getErrors().toString(), parent.hasErrors());
        AppleRunTimeMakernoteDirectory directory = metadata.getFirstDirectoryOfType(AppleRunTimeMakernoteDirectory.class);
        assertNotNull(directory);
        assertEquals(1, directory.getInt(AppleRunTimeMakernoteDirectory.CMTimeFlags));
        assertEquals(0, directory.getInt(AppleRunTimeMakernoteDirectory.CMTimeEpoch));
        assertEquals(600L, directory.getLong(AppleRunTimeMakernoteDirectory.CMTimeScale));
        assertEquals(12345L, directory.getLong(AppleRunTimeMakernoteDirectory.CMTimeValue));
    }

    @Test
    public void reportsMissingValues() throws Exception
    {
        assertError("Missing or invalid CMTime epoch", new byte[]{(byte)0xd1, 1, 2}, FLAGS, ONE);
    }

    @Test
    public void reportsNonNumericValues() throws Exception
    {
        byte[] dict = {(byte)0xd2, 1, 2, 3, 1};
        assertError("Missing or invalid CMTime epoch", dict, FLAGS, EPOCH, string("1"));
    }

    @Test
    public void reportsNonStringKeys() throws Exception
    {
        assertError("Invalid bplist dictionary key", new byte[]{(byte)0xd1, 1, 1}, ONE);
    }

    @Test
    public void reportsObjectReferencesOutOfRange() throws Exception
    {
        for (int ref : new int[]{3, 127, 128, 255})
            assertError("Invalid bplist object reference", new byte[]{(byte)0xd1, 1, (byte)ref}, FLAGS, ONE);
    }

    private static void assertError(String message, byte[]... objects) throws Exception
    {
        Metadata metadata = new Metadata();
        AppleMakernoteDirectory parent = extract(metadata, objects);

        assertNull(metadata.getFirstDirectoryOfType(AppleRunTimeMakernoteDirectory.class));
        String error = parent.getErrors().iterator().next();
        assertTrue(error, error.contains(message));
    }

    private static AppleMakernoteDirectory extract(Metadata metadata, byte[]... objects) throws Exception
    {
        AppleMakernoteDirectory parent = new AppleMakernoteDirectory();
        new AppleRunTimeReader().extract(plist(objects), metadata, parent);
        return parent;
    }

    private static byte[] string(String s)
    {
        byte[] ascii = s.getBytes(Charsets.ASCII);
        byte[] object = new byte[ascii.length + 1];
        object[0] = (byte)(0x50 | ascii.length);
        System.arraycopy(ascii, 0, object, 1, ascii.length);
        return object;
    }

    /** Builds a bplist whose top object is the first one given. */
    private static byte[] plist(byte[]... objects) throws Exception
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write("bplist00".getBytes(Charsets.ASCII));
        byte[] offsets = new byte[objects.length];
        for (int i = 0; i < objects.length; i++) {
            offsets[i] = (byte)out.size();
            out.write(objects[i]);
        }
        int tableOffset = out.size();
        out.write(offsets);
        ByteBuffer trailer = ByteBuffer.allocate(32);
        trailer.put(6, (byte)1).put(7, (byte)1);
        trailer.putLong(8, objects.length).putLong(16, 0).putLong(24, tableOffset);
        out.write(trailer.array());
        return out.toByteArray();
    }
}
