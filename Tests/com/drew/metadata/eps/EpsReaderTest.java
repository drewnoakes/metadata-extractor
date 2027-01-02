package com.drew.metadata.eps;

import com.drew.lang.annotations.NotNull;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.icc.IccDirectory;
import com.drew.metadata.iptc.IptcDirectory;
import com.drew.metadata.photoshop.PhotoshopDirectory;
import com.drew.metadata.xmp.XmpDirectory;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * @author Payton Garland
 */
public class EpsReaderTest
{
    @NotNull
    public static EpsDirectory processBytes(@NotNull String file) throws Exception
    {
        Metadata metadata = new Metadata();
        InputStream stream = new FileInputStream(new File(file));
        try {
            new EpsReader().extract(stream, metadata);
        } catch (Exception e) {
            stream.close();
            throw e;
        }

        EpsDirectory directory = metadata.getFirstDirectoryOfType(EpsDirectory.class);
        assertNotNull(directory);
        return directory;
    }

    @Test
    public void test8x8x8bitGrayscale() throws Exception
    {
        EpsDirectory directory = processBytes("Tests/Data/8x4x8bit-Grayscale.eps");

        assertEquals(4334, directory.getInt(EpsDirectory.TAG_TIFF_PREVIEW_SIZE));
        assertEquals(30, directory.getInt(EpsDirectory.TAG_TIFF_PREVIEW_OFFSET));
        assertEquals(8, directory.getInt(EpsDirectory.TAG_IMAGE_WIDTH));
        assertEquals(4, directory.getInt(EpsDirectory.TAG_IMAGE_HEIGHT));
        assertEquals(1, directory.getInt(EpsDirectory.TAG_COLOR_TYPE));
    }

    @Test
    public void testAdobeJpeg1() throws Exception
    {
        EpsDirectory directory = processBytes("Tests/Data/adobeJpeg1.eps");

        assertEquals(41802, directory.getInt(EpsDirectory.TAG_TIFF_PREVIEW_SIZE));
        assertEquals(30, directory.getInt(EpsDirectory.TAG_TIFF_PREVIEW_OFFSET));
        assertEquals(275, directory.getInt(EpsDirectory.TAG_IMAGE_WIDTH));
        assertEquals(207, directory.getInt(EpsDirectory.TAG_IMAGE_HEIGHT));
        assertEquals(3, directory.getInt(EpsDirectory.TAG_COLOR_TYPE));
    }

    @Test
    public void testTiffPreviewParentsAcrossTwoReads() throws Exception
    {
        Metadata metadata = new Metadata();
        EpsReader reader = new EpsReader();
        for (int i = 0; i < 2; i++) {
            // A TIFF preview containing IFD0 -> Exif SubIFD with a single ISO tag.
            ByteBuffer tiff = ByteBuffer.allocate(44);
            tiff.putShort((short)0x4d4d).putShort((short)42).putInt(8);
            tiff.putShort((short)1).putShort((short)0x8769).putShort((short)4).putInt(1).putInt(26).putInt(0);
            tiff.putShort((short)1).putShort((short)0x8827).putShort((short)3).putInt(1).putShort((short)(100 + i)).putShort((short)0).putInt(0);
            reader.extract(new ByteArrayInputStream(epsPreview(tiff.array())), metadata);
        }

        List<EpsDirectory> roots = new ArrayList<EpsDirectory>(metadata.getDirectoriesOfType(EpsDirectory.class));
        List<ExifIFD0Directory> ifds = new ArrayList<ExifIFD0Directory>(metadata.getDirectoriesOfType(ExifIFD0Directory.class));
        List<ExifSubIFDDirectory> subIfds = new ArrayList<ExifSubIFDDirectory>(metadata.getDirectoriesOfType(ExifSubIFDDirectory.class));
        assertEquals(6, metadata.getDirectoryCount());
        assertEquals(2, roots.size());
        assertEquals(2, ifds.size());
        assertEquals(2, subIfds.size());
        for (int i = 0; i < 2; i++) {
            assertNull(roots.get(i).getParent());
            assertEquals(44, roots.get(i).getInt(EpsDirectory.TAG_TIFF_PREVIEW_SIZE));
            assertSame(roots.get(i), ifds.get(i).getParent());
            assertSame(ifds.get(i), subIfds.get(i).getParent());
            assertEquals(100 + i, subIfds.get(i).getInt(ExifSubIFDDirectory.TAG_ISO_EQUIVALENT));
        }
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testPhotoshopTiffPreviewPreservesNestedParentsAcrossTwoReads() throws Exception
    {
        Metadata metadata = new Metadata();
        EpsReader reader = new EpsReader();
        for (int i = 0; i < 2; i++) {
            ByteArrayOutputStream resources = new ByteArrayOutputStream();
            DataOutputStream resource = new DataOutputStream(resources);
            resource.writeBytes("8BIM");
            resource.writeShort(PhotoshopDirectory.TAG_IPTC);
            resource.writeShort(0);
            resource.writeInt(6);
            resource.write(new byte[] { 0x1c, 2, 120, 0, 1, (byte)('A' + i) });
            byte[] irb = resources.toByteArray();
            byte[] icc = iccProfile();
            byte[] xmp = xmpPacket().getBytes(StandardCharsets.UTF_8);
            // Three TIFF entries, all with out-of-line metadata payloads.
            int dataOffset = 8 + 2 + 3 * 12 + 4;
            ByteBuffer tiff = ByteBuffer.allocate(dataOffset + irb.length + icc.length + xmp.length);
            tiff.putShort((short)0x4d4d).putShort((short)42).putInt(8).putShort((short)3);
            tiff.putShort((short)0x8649).putShort((short)7).putInt(irb.length).putInt(dataOffset);
            tiff.putShort((short)0x8773).putShort((short)7).putInt(icc.length).putInt(dataOffset + irb.length);
            tiff.putShort((short)0x02bc).putShort((short)1).putInt(xmp.length).putInt(dataOffset + irb.length + icc.length);
            tiff.putInt(0).put(irb).put(icc).put(xmp);
            reader.extract(new ByteArrayInputStream(epsPreview(tiff.array())), metadata);
        }

        List<EpsDirectory> roots = new ArrayList<EpsDirectory>(metadata.getDirectoriesOfType(EpsDirectory.class));
        List<ExifIFD0Directory> ifds = new ArrayList<ExifIFD0Directory>(metadata.getDirectoriesOfType(ExifIFD0Directory.class));
        List<PhotoshopDirectory> photoshop = new ArrayList<PhotoshopDirectory>(metadata.getDirectoriesOfType(PhotoshopDirectory.class));
        List<IptcDirectory> iptc = new ArrayList<IptcDirectory>(metadata.getDirectoriesOfType(IptcDirectory.class));
        List<IccDirectory> icc = new ArrayList<IccDirectory>(metadata.getDirectoriesOfType(IccDirectory.class));
        List<XmpDirectory> xmp = new ArrayList<XmpDirectory>(metadata.getDirectoriesOfType(XmpDirectory.class));
        assertEquals(12, metadata.getDirectoryCount());
        assertEquals(2, roots.size());
        assertEquals(2, ifds.size());
        assertEquals(2, photoshop.size());
        assertEquals(2, iptc.size());
        assertEquals(2, icc.size());
        assertEquals(2, xmp.size());
        for (int i = 0; i < 2; i++) {
            assertNull(roots.get(i).getParent());
            assertSame(roots.get(i), ifds.get(i).getParent());
            assertSame(ifds.get(i), photoshop.get(i).getParent());
            assertSame(photoshop.get(i), iptc.get(i).getParent());
            assertEquals(String.valueOf((char)('A' + i)), iptc.get(i).getString(IptcDirectory.TAG_CAPTION));
            assertSame(ifds.get(i), icc.get(i).getParent());
            assertEquals(132, icc.get(i).getInt(IccDirectory.TAG_PROFILE_BYTE_COUNT));
            assertSame(ifds.get(i), xmp.get(i).getParent());
            assertEquals("image/eps", xmp.get(i).getXMPMeta().getPropertyString("http://purl.org/dc/elements/1.1/", "format"));
        }
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testCommentBlockParentsAcrossTwoReads() throws Exception
    {
        Metadata metadata = new Metadata();
        EpsReader reader = new EpsReader();
        for (int i = 0; i < 2; i++) {
            ByteArrayOutputStream resources = new ByteArrayOutputStream();
            DataOutputStream resource = new DataOutputStream(resources);
            resource.writeBytes("8BIM");
            resource.writeShort(PhotoshopDirectory.TAG_IPTC);
            resource.writeShort(0);
            resource.writeInt(6);
            resource.write(new byte[] { 0x1c, 2, 120, 0, 1, (byte)('A' + i) });
            reader.extract(new ByteArrayInputStream(epsComments(resources.toByteArray(), iccProfile(), xmpPacket())), metadata);
        }

        List<EpsDirectory> roots = new ArrayList<EpsDirectory>(metadata.getDirectoriesOfType(EpsDirectory.class));
        List<PhotoshopDirectory> photoshop = new ArrayList<PhotoshopDirectory>(metadata.getDirectoriesOfType(PhotoshopDirectory.class));
        List<IptcDirectory> iptc = new ArrayList<IptcDirectory>(metadata.getDirectoriesOfType(IptcDirectory.class));
        List<IccDirectory> icc = new ArrayList<IccDirectory>(metadata.getDirectoriesOfType(IccDirectory.class));
        List<XmpDirectory> xmp = new ArrayList<XmpDirectory>(metadata.getDirectoriesOfType(XmpDirectory.class));
        assertEquals(10, metadata.getDirectoryCount());
        assertEquals(2, roots.size());
        assertEquals(2, photoshop.size());
        assertEquals(2, iptc.size());
        assertEquals(2, icc.size());
        assertEquals(2, xmp.size());
        for (int i = 0; i < 2; i++) {
            assertNull(roots.get(i).getParent());
            assertSame(roots.get(i), photoshop.get(i).getParent());
            assertSame(photoshop.get(i), iptc.get(i).getParent());
            assertEquals(String.valueOf((char)('A' + i)), iptc.get(i).getString(IptcDirectory.TAG_CAPTION));
            assertSame(roots.get(i), icc.get(i).getParent());
            assertEquals(132, icc.get(i).getInt(IccDirectory.TAG_PROFILE_BYTE_COUNT));
            assertSame(roots.get(i), xmp.get(i).getParent());
            assertEquals("image/eps", xmp.get(i).getXMPMeta().getPropertyString("http://purl.org/dc/elements/1.1/", "format"));
        }
        assertFalse(metadata.hasErrors());
    }

    @Test
    public void testMalformedCommentBlocksRetainEpsParent() throws Exception
    {
        Metadata metadata = new Metadata();
        new EpsReader().extract(new ByteArrayInputStream(epsComments(new byte[] { '8', 'B' }, new byte[4], "<broken>")), metadata);

        EpsDirectory root = metadata.getFirstDirectoryOfType(EpsDirectory.class);
        assertNotNull(root);
        assertNull(root.getParent());
        assertFalse(root.hasErrors());
        assertEquals(4, metadata.getDirectoryCount());
        assertNotNull(metadata.getFirstDirectoryOfType(PhotoshopDirectory.class));
        assertNotNull(metadata.getFirstDirectoryOfType(IccDirectory.class));
        assertNotNull(metadata.getFirstDirectoryOfType(XmpDirectory.class));
        for (com.drew.metadata.Directory directory : metadata.getDirectories()) {
            if (directory == root)
                continue;
            assertSame(root, directory.getParent());
            assertTrue(directory.hasErrors());
        }
    }

    @Test
    public void testMalformedImageDataIsReported() throws Exception
    {
        String[] invalid = { "", "1000", "1000 1000 8", "x 1000 8 3", "1000 99999999999 8 3", "1000 1000 8 ?" };
        for (String imageData : invalid) {
            EpsDirectory directory = processImageData(imageData);
            assertEquals(imageData, 1, directory.getErrorCount());
            assertEquals(imageData, directory.getString(EpsDirectory.TAG_IMAGE_DATA));
            assertFalse(imageData, directory.containsTag(EpsDirectory.TAG_IMAGE_WIDTH));
            // The comments that follow are still read
            assertEquals(imageData, "abc", directory.getString(EpsDirectory.TAG_TITLE));
        }
    }

    @Test
    public void testImageDataWithRepeatedSpaces() throws Exception
    {
        EpsDirectory directory = processImageData("1000  500 8   3 1 1000 7 \"beginimage\"");
        assertFalse(directory.hasErrors());
        assertEquals(1000, directory.getInt(EpsDirectory.TAG_IMAGE_WIDTH));
        assertEquals(500, directory.getInt(EpsDirectory.TAG_IMAGE_HEIGHT));
        assertEquals(3, directory.getInt(EpsDirectory.TAG_COLOR_TYPE));
    }

    private static EpsDirectory processImageData(String imageData) throws Exception
    {
        String eps = "%!PS-Adobe-3.0 EPSF-3.0\n%ImageData: " + imageData + "\n%%Title: abc\nend\n";
        Metadata metadata = new Metadata();
        new EpsReader().extract(new ByteArrayInputStream(eps.getBytes(StandardCharsets.US_ASCII)), metadata);
        return metadata.getFirstDirectoryOfType(EpsDirectory.class);
    }

    private static byte[] epsPreview(byte[] tiff)
    {
        byte[] postscript = "%!PS\nend\n".getBytes(StandardCharsets.US_ASCII);
        ByteBuffer eps = ByteBuffer.allocate(32 + tiff.length + postscript.length);
        eps.putInt(0xc5d0d3c6).order(ByteOrder.LITTLE_ENDIAN);
        eps.putInt(32 + tiff.length).putInt(postscript.length);
        eps.putInt(0).putInt(0).putInt(32).putInt(tiff.length).putInt(0);
        eps.put(tiff).put(postscript);
        return eps.array();
    }

    private static byte[] iccProfile()
    {
        ByteBuffer icc = ByteBuffer.allocate(132);
        icc.putInt(132);
        icc.position(24);
        icc.putShort((short)2026).putShort((short)1).putShort((short)2);
        icc.putShort((short)3).putShort((short)4).putShort((short)5);
        return icc.array();
    }

    private static String xmpPacket()
    {
        return "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
            + "<rdf:Description rdf:about=\"\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" dc:format=\"image/eps\"/>"
            + "</rdf:RDF></x:xmpmeta>";
    }

    private static byte[] epsComments(byte[] photoshop, byte[] icc, String xmp)
    {
        return ("%!PS\n%BeginPhotoshop\n" + hexComment(photoshop) + "%EndPhotoshop\n"
            + "%%BeginICCProfile\n" + hexComment(icc) + "%%EndICCProfile\n"
            + "%begin_xml_packet\n" + xmp + "<?xpacket end=\"w\"?>\nend\n").getBytes(StandardCharsets.UTF_8);
    }

    private static String hexComment(byte[] bytes)
    {
        StringBuilder result = new StringBuilder("% ");
        for (byte b : bytes)
            result.append(String.format("%02X", b & 0xff));
        return result.append('\n').toString();
    }
}
