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
 *    https://github.com/drewnoakes/metadata-extractor/
 *    https://github.com/drewnoakes/metadata-extractor
 */

package com.drew.lang;

import org.junit.Test;

import java.util.Locale;

import static org.junit.Assert.assertEquals;

/**
 * @author Drew Noakes https://drewnoakes.com
 */
public class GeoLocationTest
{
    @Test
    public void testDecimalToDegreesMinutesSeconds() throws Exception
    {
        double[] dms = GeoLocation.decimalToDegreesMinutesSeconds(1);
        assertEquals(1.0, dms[0], 0.0001);
        assertEquals(0.0, dms[1], 0.0001);
        assertEquals(0.0, dms[2], 0.0001);

        dms = GeoLocation.decimalToDegreesMinutesSeconds(-12.3216);
        assertEquals(-12.0, dms[0], 0.0001);
        assertEquals(19.0, dms[1], 0.0001);
        assertEquals(17.76, dms[2], 0.0001);

        dms = GeoLocation.decimalToDegreesMinutesSeconds(32.698);
        assertEquals(32.0, dms[0], 0.0001);
        assertEquals(41.0, dms[1], 0.0001);
        assertEquals(52.8, dms[2], 0.0001);
    }

    @Test
    public void testNegativeFractionalDegree()
    {
        double[] dms = GeoLocation.decimalToDegreesMinutesSeconds(-0.1278);
        assertEquals(0, Double.compare(-0.0, dms[0]));
        assertEquals(7.0, dms[1], 0.0001);
        assertEquals(40.08, dms[2], 0.0001);
    }

    @Test
    public void testDecimalToDegreesMinutesSecondsString()
    {
        Locale original = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.US);
            assertEquals("0\u00B0 0' 0\"", GeoLocation.decimalToDegreesMinutesSecondsString(0));
            assertEquals("0\u00B0 0' 0\"", GeoLocation.decimalToDegreesMinutesSecondsString(-0.0));
            assertEquals("1\u00B0 0' 0\"", GeoLocation.decimalToDegreesMinutesSecondsString(1));
            assertEquals("-1\u00B0 0' 0\"", GeoLocation.decimalToDegreesMinutesSecondsString(-1));
            assertEquals("-12\u00B0 19' 17.76\"", GeoLocation.decimalToDegreesMinutesSecondsString(-12.3216));

            String positive = GeoLocation.decimalToDegreesMinutesSecondsString(0.1278);
            assertEquals("-" + positive, GeoLocation.decimalToDegreesMinutesSecondsString(-0.1278));
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }
    }

    @Test
    public void testToDMSString()
    {
        Locale original = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.US);
            GeoLocation quito = new GeoLocation(-0.1807, -78.4678);
            assertEquals("-0\u00B0 10' 50.52\", -78\u00B0 28' 4.08\"", quito.toDMSString());
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }
    }
}
