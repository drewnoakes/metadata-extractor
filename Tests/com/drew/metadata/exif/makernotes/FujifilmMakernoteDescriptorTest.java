package com.drew.metadata.exif.makernotes;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FujifilmMakernoteDescriptorTest
{
    @Test
    public void getColorSaturationDescriptionNamesMonochromeFilters()
    {
        assertEquals("None (B&W)", getColorSaturationDescription(0x300));
        assertEquals("B&W Red Filter", getColorSaturationDescription(0x301));
        assertEquals("B&W Yellow Filter", getColorSaturationDescription(0x302));
        assertEquals("B&W Green Filter", getColorSaturationDescription(0x303));
        assertEquals("B&W Sepia", getColorSaturationDescription(0x310));
    }

    private static String getColorSaturationDescription(int value)
    {
        FujifilmMakernoteDirectory directory = new FujifilmMakernoteDirectory();
        directory.setInt(FujifilmMakernoteDirectory.TAG_COLOR_SATURATION, value);

        return new FujifilmMakernoteDescriptor(directory).getDescription(FujifilmMakernoteDirectory.TAG_COLOR_SATURATION);
    }
}
