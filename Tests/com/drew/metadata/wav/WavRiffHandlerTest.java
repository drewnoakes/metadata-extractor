package com.drew.metadata.wav;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.Assert.assertEquals;

public class WavRiffHandlerTest
{
    @Test
    public void readsEmptyInfoValue() throws Exception
    {
        // A zero length chunk leaves nothing to trim, so trimming before decoding is the only safe order.
        WavDirectory directory = read(wav(info("IART", new byte[0]), info("INAM", bytes("Title\0"))));

        assertEquals("", directory.getString(WavDirectory.TAG_ARTIST));
        assertEquals("Title", directory.getString(WavDirectory.TAG_TITLE));
    }

    @Test
    public void keepsLastCharacterOfUnterminatedInfoValue() throws Exception
    {
        WavDirectory directory = read(wav(info("IART", bytes("Artist")), info("INAM", bytes("Title\0\0"))));

        assertEquals("Artist", directory.getString(WavDirectory.TAG_ARTIST));
        assertEquals("Title", directory.getString(WavDirectory.TAG_TITLE));
    }

    @Test
    public void decodesInfoValueIndependentlyOfThePlatformCharset() throws Exception
    {
        // 0xE9 is a complete character in the single byte encoding these chunks use, but an
        // incomplete sequence in UTF-8, which is the default charset on current JVMs.
        WavDirectory directory = read(wav(info("IART", new byte[]{'C', 'a', 'f', (byte)0xE9, 0})));

        assertEquals("Caf\u00e9", directory.getString(WavDirectory.TAG_ARTIST));
    }

    private static WavDirectory read(byte[] bytes) throws Exception
    {
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes), bytes.length);
        return metadata.getFirstDirectoryOfType(WavDirectory.class);
    }

    private static byte[] bytes(String value)
    {
        byte[] result = new byte[value.length()];
        for (int i = 0; i < value.length(); i++)
            result[i] = (byte)value.charAt(i);
        return result;
    }

    /** Builds an INFO chunk holding {@code payload} verbatim. */
    private static byte[] info(String fourCC, byte[] payload) throws IOException
    {
        ByteArrayOutputStream chunk = new ByteArrayOutputStream();
        fourCC(chunk, fourCC);
        int32LE(chunk, payload.length);
        chunk.write(payload);
        if ((payload.length & 1) == 1)
            chunk.write(0);
        return chunk.toByteArray();
    }

    /** Builds a WAVE file whose LIST/INFO holds the given chunks, preceded by a minimal PCM "fmt " chunk. */
    private static byte[] wav(byte[]... infoChunks) throws IOException
    {
        ByteArrayOutputStream format = new ByteArrayOutputStream();
        int16LE(format, 1);                          // PCM
        int16LE(format, 2);                          // channels
        int32LE(format, 44100);                      // samples per second
        int32LE(format, 176400);                     // bytes per second
        int16LE(format, 4);                          // block alignment
        int16LE(format, 16);                         // bits per sample

        ByteArrayOutputStream list = new ByteArrayOutputStream();
        fourCC(list, "INFO");
        for (byte[] chunk : infoChunks)
            list.write(chunk);

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        fourCC(body, "WAVE");                        // RIFF identifier
        fourCC(body, "fmt ");
        int32LE(body, format.size());
        body.write(format.toByteArray());
        fourCC(body, "LIST");
        int32LE(body, list.size());
        body.write(list.toByteArray());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        fourCC(out, "RIFF");
        int32LE(out, body.size());
        body.writeTo(out);
        return out.toByteArray();
    }

    private static void fourCC(ByteArrayOutputStream out, String value)
    {
        for (int i = 0; i < 4; i++) {
            out.write(value.charAt(i));
        }
    }

    private static void int16LE(ByteArrayOutputStream out, int value)
    {
        out.write(value);
        out.write(value >> 8);
    }

    private static void int32LE(ByteArrayOutputStream out, int value)
    {
        out.write(value);
        out.write(value >> 8);
        out.write(value >> 16);
        out.write(value >> 24);
    }
}
