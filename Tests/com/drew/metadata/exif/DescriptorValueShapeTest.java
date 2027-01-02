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
package com.drew.metadata.exif;

import com.drew.lang.Rational;
import com.drew.metadata.Directory;
import com.drew.metadata.StringValue;
import com.drew.metadata.exif.makernotes.*;
import org.junit.Test;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * A TIFF entry declares its own type and count, so any tag of these directories can hold any type of value, with any
 * number of elements. Describing such a tag must not throw.
 */
public class DescriptorValueShapeTest
{
    private static final Class<?>[] DIRECTORIES = {
        AppleMakernoteDirectory.class,
        CanonMakernoteDirectory.class,
        CasioType1MakernoteDirectory.class,
        CasioType2MakernoteDirectory.class,
        DjiMakernoteDirectory.class,
        ExifIFD0Directory.class,
        ExifImageDirectory.class,
        ExifInteropDirectory.class,
        ExifSubIFDDirectory.class,
        FujifilmMakernoteDirectory.class,
        GpsDirectory.class,
        KyoceraMakernoteDirectory.class,
        LeicaMakernoteDirectory.class,
        LeicaType5MakernoteDirectory.class,
        NikonType1MakernoteDirectory.class,
        NikonType2MakernoteDirectory.class,
        OlympusCameraSettingsMakernoteDirectory.class,
        OlympusEquipmentMakernoteDirectory.class,
        OlympusFocusInfoMakernoteDirectory.class,
        OlympusImageProcessingMakernoteDirectory.class,
        OlympusMakernoteDirectory.class,
        OlympusRawDevelopment2MakernoteDirectory.class,
        OlympusRawDevelopmentMakernoteDirectory.class,
        OlympusRawInfoMakernoteDirectory.class,
        PanasonicMakernoteDirectory.class,
        PanasonicRawIFD0Directory.class,
        PentaxMakernoteDirectory.class,
        RicohMakernoteDirectory.class,
        SamsungType2MakernoteDirectory.class,
        SanyoMakernoteDirectory.class,
        SigmaMakernoteDirectory.class,
        SonyType1MakernoteDirectory.class,
        SonyType6MakernoteDirectory.class
    };

    @Test
    public void testAnyValueCanBeDescribed() throws Exception
    {
        List<Object> values = createValues();
        List<String> failures = new ArrayList<String>();

        for (Class<?> directoryClass : DIRECTORIES) {
            Directory names = (Directory)directoryClass.getDeclaredConstructor().newInstance();
            for (int tagType = 0; tagType <= 0xFFFF; tagType++) {
                if (!names.hasTagName(tagType))
                    continue;
                for (Object value : values) {
                    Directory directory = (Directory)directoryClass.getDeclaredConstructor().newInstance();
                    try {
                        if (value.getClass().isArray())
                            directory.setObjectArray(tagType, value);
                        else
                            directory.setObject(tagType, value);
                        directory.getDescription(tagType);
                    } catch (RuntimeException e) {
                        failures.add(String.format("%s, %s, %s: %s", names.getName(), names.getTagName(tagType), describe(value), e));
                        break;
                    }
                }
            }
        }

        assertTrue(failures.size() + " tags threw: " + failures, failures.isEmpty());
    }

    private static List<Object> createValues()
    {
        List<Object> values = new ArrayList<Object>();
        int[] numbers = { 0, 1, -1, 0x80, Integer.MIN_VALUE, Integer.MAX_VALUE };
        for (int number : numbers) {
            values.add(number);
            values.add((long)number);
            values.add((float)number);
            values.add((double)number);
            values.add(new Rational(number, 0));
            values.add(new Rational(number, 1));
            for (int length = 0; length <= 8; length++) {
                int[] ints = new int[length];
                short[] shorts = new short[length];
                long[] longs = new long[length];
                byte[] bytes = new byte[length];
                float[] floats = new float[length];
                double[] doubles = new double[length];
                Rational[] rationals = new Rational[length];
                for (int i = 0; i < length; i++) {
                    ints[i] = number;
                    shorts[i] = (short)number;
                    longs[i] = number;
                    bytes[i] = (byte)number;
                    floats[i] = number;
                    doubles[i] = number;
                    rationals[i] = new Rational(number, 1);
                }
                values.add(ints);
                values.add(shorts);
                values.add(longs);
                values.add(bytes);
                values.add(floats);
                values.add(doubles);
                values.add(rationals);
                values.add(new StringValue(bytes, null));
            }
        }
        return values;
    }

    private static String describe(Object value)
    {
        return value.getClass().isArray()
            ? value.getClass().getComponentType().getSimpleName() + "[" + Array.getLength(value) + "]"
            : value.getClass().getSimpleName() + " " + value;
    }

    @Test
    public void testShortArraysKeepTheirValues()
    {
        Directory olympus = new OlympusCameraSettingsMakernoteDirectory();
        olympus.setIntArray(OlympusCameraSettingsMakernoteDirectory.TagNoiseFilter, new int[] { 1, -2 });
        olympus.setIntArray(OlympusCameraSettingsMakernoteDirectory.TagDriveMode, new int[] { 1 });
        olympus.setIntArray(OlympusCameraSettingsMakernoteDirectory.TagPanoramaMode, new int[] { 2 });
        olympus.setInt(OlympusCameraSettingsMakernoteDirectory.TagFlashMode, 0x40);

        assertEquals("1 -2", olympus.getDescription(OlympusCameraSettingsMakernoteDirectory.TagNoiseFilter));
        assertEquals("Continuous Shooting", olympus.getDescription(OlympusCameraSettingsMakernoteDirectory.TagDriveMode));
        assertEquals("Right to Left", olympus.getDescription(OlympusCameraSettingsMakernoteDirectory.TagPanoramaMode));
        assertEquals("Unknown (64)", olympus.getDescription(OlympusCameraSettingsMakernoteDirectory.TagFlashMode));

        // Complete values are described as before
        olympus.setIntArray(OlympusCameraSettingsMakernoteDirectory.TagNoiseFilter, new int[] { 1, -2, 1 });
        olympus.setIntArray(OlympusCameraSettingsMakernoteDirectory.TagDriveMode, new int[] { 1, 3 });
        olympus.setIntArray(OlympusCameraSettingsMakernoteDirectory.TagPanoramaMode, new int[] { 2, 4 });

        assertEquals("High", olympus.getDescription(OlympusCameraSettingsMakernoteDirectory.TagNoiseFilter));
        assertEquals("Continuous Shooting, Shot 3", olympus.getDescription(OlympusCameraSettingsMakernoteDirectory.TagDriveMode));
        assertEquals("Right to Left, Shot 4", olympus.getDescription(OlympusCameraSettingsMakernoteDirectory.TagPanoramaMode));
    }
}
