package com.drew.metadata.exif.makernotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class AppleRunTimeMakernoteDescriptorTest
{
    @Test
    public void getValueDescriptionReturnsNullForZeroScaleInsteadOfDividingByZero()
    {
        AppleRunTimeMakernoteDirectory directory = new AppleRunTimeMakernoteDirectory();
        directory.setLong(AppleRunTimeMakernoteDirectory.CMTimeFlags, 1);
        directory.setLong(AppleRunTimeMakernoteDirectory.CMTimeValue, 1000);
        directory.setLong(AppleRunTimeMakernoteDirectory.CMTimeScale, 0);

        AppleRunTimeMakernoteDescriptor descriptor = new AppleRunTimeMakernoteDescriptor(directory);

        // CMTimeScale 0 encodes an indefinite time; must not throw ArithmeticException
        assertNull(descriptor.getDescription(AppleRunTimeMakernoteDirectory.CMTimeValue));
    }

    @Test
    public void getValueDescriptionFormatsSeconds()
    {
        AppleRunTimeMakernoteDirectory directory = new AppleRunTimeMakernoteDirectory();
        directory.setLong(AppleRunTimeMakernoteDirectory.CMTimeFlags, 1);
        directory.setLong(AppleRunTimeMakernoteDirectory.CMTimeValue, 6000);
        directory.setLong(AppleRunTimeMakernoteDirectory.CMTimeScale, 3000);

        AppleRunTimeMakernoteDescriptor descriptor = new AppleRunTimeMakernoteDescriptor(directory);

        assertEquals("2 seconds", descriptor.getDescription(AppleRunTimeMakernoteDirectory.CMTimeValue));
    }
}
