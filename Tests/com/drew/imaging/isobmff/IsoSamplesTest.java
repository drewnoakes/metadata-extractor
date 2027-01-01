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
package com.drew.imaging.isobmff;

import com.drew.lang.SequentialReader;
import com.drew.lang.annotations.NotNull;
import com.drew.lang.annotations.Nullable;
import com.drew.metadata.Metadata;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class IsoSamplesTest
{
    private static final IsoBoxLayout PLAIN = new IsoBoxLayout()
    {
        @Override
        public boolean enterContainer(@NotNull IsoBoxContext box)
        {
            return true;
        }
    };

    private static final class Recorder implements IsoSamples.SampleReader
    {
        final List<String> samples = new ArrayList<String>();

        @Override
        public boolean accepts(@NotNull IsoSamples.Track track)
        {
            return "meta".equals(track.getHandlerType()) && "mebx".equals(track.getFormat());
        }

        @Override
        public void readSample(@NotNull IsoBoxContext file, @NotNull IsoSamples.Track track, @NotNull IsoSamples.Sample sample, @NotNull SequentialReader data) throws IOException
        {
            samples.add(track.getIndex() + ":" + sample.getIndex() + "=" + data.getString((int) sample.getSize()));
        }
    }

    /** Reads the text tracks that are not chapter tracks, with each sample's time. */
    private static final class TextRecorder implements IsoSamples.SampleReader
    {
        final List<String> samples = new ArrayList<String>();
        final List<String> tracks = new ArrayList<String>();

        @Override
        public boolean accepts(@NotNull IsoSamples.Track track)
        {
            return "text".equals(track.getHandlerType()) && "tx3g".equals(track.getFormat()) && !track.isReferencedAs("chap");
        }

        @Override
        public void readSample(@NotNull IsoBoxContext file, @NotNull IsoSamples.Track track, @NotNull IsoSamples.Sample sample, @NotNull SequentialReader data) throws IOException
        {
            String track_ = track.getId() + "/" + track.getTimescale() + "/" + Integer.toHexString(track.getLanguageCode());
            if (!tracks.contains(track_))
                tracks.add(track_);
            samples.add(track.getId() + ":" + sample.getIndex() + "@" + sample.getTime() + "+" + sample.getDuration() + "=" + data.getString((int) sample.getSize()));
        }
    }

    @Test
    public void testSamplesOfAcceptedTracksAreRead() throws Exception
    {
        Recorder recorder = new Recorder();
        List<String> errors = new ArrayList<String>();
        read(file(false), recorder, errors);
        assertEquals(Arrays.asList("1:0=aa", "1:1=bbb", "1:2=c"), recorder.samples);
        assertTrue(errors.isEmpty());
    }

    /** A file with one {@code meta} track of one sample whose {@code stsd} is {@code stsd}. */
    private static byte[] fileWithSampleDescription(byte[] stsd)
    {
        byte[] hdlr = box("hdlr", new byte[8], ascii("meta"), new byte[13]);
        byte[] stsz = box("stsz", new byte[4], int32(1), int32(1));
        byte[] stsc = box("stsc", new byte[4], int32(1), int32(1), int32(1), int32(1));
        byte[] probe = box("moov", box("trak", box("mdia", hdlr, box("minf", box("stbl", stsd, stsc, stsz, stco(0))))));
        return join(box("moov", box("trak", box("mdia", hdlr, box("minf", box("stbl", stsd, stsc, stsz, stco(probe.length + 8)))))),
            box("mdat", ascii("x")));
    }

    /** Records the sample entry of each track as {@code accepts} and {@code readSample} see it. */
    private static final class EntryRecorder implements IsoSamples.SampleReader
    {
        final List<byte[]> whenAsked = new ArrayList<byte[]>();
        final List<byte[]> whenRead = new ArrayList<byte[]>();

        @Override
        public boolean accepts(@NotNull IsoSamples.Track track)
        {
            whenAsked.add(track.getSampleEntry());
            return true;
        }

        @Override
        public void readSample(@NotNull IsoBoxContext file, @NotNull IsoSamples.Track track, @NotNull IsoSamples.Sample sample, @NotNull SequentialReader data)
        {
            whenRead.add(track.getSampleEntry());
        }
    }

    @Test
    public void testATrackHasItsFirstSampleEntry() throws Exception
    {
        // the fields of a sample entry, then a box of the format; a second entry is not kept
        byte[] fields = {0, 0, 0, 0, 0, 0, 0, 1};
        byte[] keys = box("keys", box("abcd", ascii("value")));
        byte[] entry = join(fields, keys);
        byte[] extended = join(int32(1), ascii("mebx"), int64(16 + entry.length), entry);
        for (byte[] first : Arrays.asList(box("mebx", entry), extended)) {
            byte[] stsd = box("stsd", new byte[4], int32(2), first, box("mebx", new byte[8]));
            assertSampleEntry(stsd, entry);
        }
    }

    @Test
    public void testAZeroSizeSampleEntryEndsAtItsDescriptionBox() throws Exception
    {
        byte[] entry = {0, 0, 0, 0, 0, 0, 0, 1};
        byte[] stsd = box("stsd", new byte[4], int32(1), int32(0), ascii("mebx"), entry);
        assertSampleEntry(stsd, entry);
    }

    @Test
    public void testAZeroSizeSampleEntryInAnUnboundedDescriptionEndsAtEof() throws Exception
    {
        byte[] entry = {0, 0, 0, 0, 0, 0, 0, 1};
        byte[] file = join(new byte[4], int32(1), int32(0), ascii("mebx"), entry);
        for (String type : Arrays.asList("stsd", "stbl", "minf", "mdia", "trak", "moov"))
            file = join(int32(0), ascii(type), file);
        EntryRecorder recorder = new EntryRecorder();
        List<String> errors = new ArrayList<String>();
        read(file, recorder, errors);

        assertEquals(2, recorder.whenAsked.size());
        assertArrayEquals(entry, recorder.whenAsked.get(0));
        assertArrayEquals(entry, recorder.whenAsked.get(1));
        assertTrue(errors.toString(), errors.isEmpty());
    }

    private static void assertSampleEntry(byte[] stsd, byte[] expected) throws Exception
    {
        EntryRecorder recorder = new EntryRecorder();
        List<String> errors = new ArrayList<String>();
        read(fileWithSampleDescription(stsd), recorder, errors);

        // asked once the sample description is read and again once 'moov' is
        assertEquals(2, recorder.whenAsked.size());
        assertArrayEquals(expected, recorder.whenAsked.get(0));
        assertArrayEquals(expected, recorder.whenAsked.get(1));
        assertEquals(1, recorder.whenRead.size());
        assertArrayEquals(expected, recorder.whenRead.get(0));
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void testASampleEntryIsKeptAsFarAsItsBoxHoldsIt() throws Exception
    {
        // an entry that claims 1000 bytes in a box that holds 12 of it, then one with an invalid size
        byte[] claimsMore = box("stsd", new byte[4], int32(1), int32(1000), ascii("mebx"), new byte[] {1, 2, 3, 4});
        EntryRecorder recorder = new EntryRecorder();
        List<String> errors = new ArrayList<String>();
        read(fileWithSampleDescription(claimsMore), recorder, errors);
        assertArrayEquals(new byte[] {1, 2, 3, 4}, recorder.whenAsked.get(0));

        byte[] tooSmall = box("stsd", new byte[4], int32(1), int32(4), ascii("mebx"), new byte[] {1, 2, 3, 4});
        recorder = new EntryRecorder();
        read(fileWithSampleDescription(tooSmall), recorder, errors);
        assertNull(recorder.whenAsked.get(0));

        byte[] none = box("stsd", new byte[4], int32(0));
        recorder = new EntryRecorder();
        read(fileWithSampleDescription(none), recorder, errors);
        assertNull(recorder.whenAsked.get(0));
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void testALargeSampleEntryIsKeptUpToItsLimit() throws Exception
    {
        byte[] entry = new byte[64 * 1024 + 1];
        Arrays.fill(entry, (byte) 1);
        byte[] type = ascii("mebx");
        for (byte[] header : Arrays.asList(join(int32(8 + entry.length), type), join(int32(0), type),
            join(int32(1), type, int64(Long.MAX_VALUE)))) {
            assertSampleEntry(box("stsd", new byte[4], int32(1), header, entry), Arrays.copyOf(entry, 64 * 1024));
        }
    }

    @Test
    public void testInvalidExtendedSampleEntrySizeIsReported() throws Exception
    {
        for (long size : new long[] {15, Long.MIN_VALUE}) {
            byte[] stsd = box("stsd", new byte[4], int32(1), int32(1), ascii("mebx"), int64(size), new byte[8]);
            EntryRecorder recorder = new EntryRecorder();
            List<String> errors = new ArrayList<String>();
            read(fileWithSampleDescription(stsd), recorder, errors);

            assertEquals(1, errors.size());
            assertTrue(errors.get(0), errors.get(0).contains("Invalid large sample entry size"));
            assertEquals(1, recorder.whenRead.size());
            assertNull(recorder.whenRead.get(0));
        }
    }

    @Test
    public void testSamplesBeforeMoovAreKeptUntilMoovIsRead() throws Exception
    {
        Recorder recorder = new Recorder();
        List<String> errors = new ArrayList<String>();
        read(file(true), recorder, errors);
        assertEquals(Arrays.asList("1:0=aa", "1:1=bbb", "1:2=c"), recorder.samples);
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void testSamplesBeforeMoovAreReportedWhenNotKept() throws Exception
    {
        Recorder recorder = new Recorder();
        List<String> errors = new ArrayList<String>();
        // a buffer limit of 0 keeps nothing
        IsoBoxReaders readers = new IsoBoxReaders(PLAIN, Collections.singletonList(IsoSamples.readers(recorder, 100)), 0);
        readers.read(new ByteArrayInputStream(file(true)), IsoBoxContext.root(new Metadata(), collect(errors)));
        assertTrue(recorder.samples.isEmpty());
        assertEquals(1, errors.size());
        assertTrue(errors.get(0), errors.get(0).contains("not read"));
    }

    @Test
    public void testSampleCountIsCapped() throws Exception
    {
        Recorder recorder = new Recorder();
        IsoBoxReaders readers = new IsoBoxReaders(PLAIN, Collections.singletonList(IsoSamples.readers(recorder, 2)));
        readers.read(new IsoBoxIterator(new ByteArrayInputStream(file(false))), IsoBoxContext.root(new Metadata(), collect(new ArrayList<String>())));
        assertEquals(Arrays.asList("1:0=aa", "1:1=bbb"), recorder.samples);
    }

    @Test
    public void testCappedTracksAreReported() throws Exception
    {
        List<String> errors = new ArrayList<String>();
        new IsoBoxReaders(PLAIN, Collections.singletonList(IsoSamples.readers(new Recorder(), 2)))
            .read(new IsoBoxIterator(new ByteArrayInputStream(file(false))), IsoBoxContext.root(new Metadata(), collect(errors)));
        assertEquals(Collections.singletonList("Track 0 has more than 2 samples; the rest are not read"), errors);
    }

    @Test
    public void testSamplesOfTrackFragmentsAreRead() throws Exception
    {
        Recorder recorder = new Recorder();
        List<String> errors = new ArrayList<String>();
        byte[] tkhd = box("tkhd", new byte[12], int32(7), new byte[4]);
        byte[] hdlr = box("hdlr", new byte[8], ascii("meta"), new byte[13]);
        byte[] stsd = box("stsd", new byte[4], int32(1), box("mebx", new byte[8]));
        byte[] trak = box("trak", tkhd, box("mdia", hdlr, box("minf", box("stbl", stsd))));
        // trex: track 7, default sample size 2
        byte[] mvex = box("mvex", box("trex", new byte[4], int32(7), int32(1), int32(0), int32(2), int32(0)));
        byte[] moov = box("moov", box("trak", box("tkhd", new byte[12], int32(1), new byte[4])), trak, mvex);
        // tfhd: track 7, default-base-is-moof; trun: data offset, two samples of the default size
        byte[] traf = box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(7)),
            box("trun", new byte[] {0, 0, 0, 1}, int32(2), int32(0)));
        int dataOffset = 8 + traf.length + 8;
        traf = box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(7)),
            box("trun", new byte[] {0, 0, 0, 1}, int32(2), int32(dataOffset)));
        // a second run in the same fragment, without data offset, continues after the first one, with explicit sizes
        byte[] traf2 = box("traf", box("tfhd", new byte[] {0, 0, 0, 0}, int32(7)),
            box("trun", new byte[] {0, 0, 2, 0}, int32(1), int32(3)));
        byte[] moof = box("moof", traf, traf2);
        dataOffset = 8 + traf.length + traf2.length + 8;
        traf = box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(7)),
            box("trun", new byte[] {0, 0, 0, 1}, int32(2), int32(dataOffset)));
        moof = box("moof", traf, traf2);
        byte[] file = join(moov, moof, box("mdat", ascii("aabbccc")));
        new IsoBoxReaders(PLAIN, Collections.singletonList(IsoSamples.readers(recorder, 100)))
            .read(new IsoBoxIterator(new ByteArrayInputStream(file)), IsoBoxContext.root(new Metadata(), collect(errors)));
        assertEquals(Arrays.asList("1:0=aa", "1:1=bb", "1:2=ccc"), recorder.samples);
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void testCompactSampleSizesAreRead() throws Exception
    {
        Recorder recorder = new Recorder();
        byte[] stz2 = box("stz2", new byte[4], new byte[] {0, 0, 0, 4}, int32(3), new byte[] {0x23, 0x10});
        byte[] probe = box("moov", trak("meta", "mebx", stsc(), stz2, stco(0, 0)));
        int start = probe.length + 8;
        byte[] moov = box("moov", trak("meta", "mebx", stsc(), stz2, stco(start, start + 9)));
        read(join(moov, box("mdat", ascii("aabbbXXXXc"))), recorder, new ArrayList<String>());
        assertEquals(Arrays.asList("0:0=aa", "0:1=bbb", "0:2=c"), recorder.samples);
    }

    private static final int ENG = (5 << 10) | (14 << 5) | 7;

    @Test
    public void testTimesComeFromTheTimeToSampleTable() throws Exception
    {
        byte[] data = ascii("aabbbc");
        byte[] stts = box("stts", new byte[4], int32(2), int32(2), int32(500), int32(1), int32(2000));
        byte[] stsc = box("stsc", new byte[4], int32(1), int32(1), int32(3), int32(1));
        byte[] stsz = box("stsz", new byte[4], int32(0), int32(3), int32(2), int32(3), int32(1));
        byte[] probe = box("moov", textTrak(3, null, stts, stsc, stsz, stco(0)));
        byte[] file = join(box("moov", textTrak(3, null, stts, stsc, stsz, stco(probe.length + 8))), box("mdat", data));
        TextRecorder recorder = new TextRecorder();
        List<String> errors = new ArrayList<String>();
        read(file, recorder, errors);
        assertEquals(Arrays.asList("3:0@0+500=aa", "3:1@500+500=bbb", "3:2@1000+2000=c"), recorder.samples);
        assertEquals(Collections.singletonList("3/1000/" + Integer.toHexString(ENG)), recorder.tracks);
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void testReferencesFromLaterTracksAreKnownBeforeSamplesAreRead() throws Exception
    {
        byte[] stts = box("stts", new byte[4], int32(1), int32(1), int32(1000));
        byte[] stsc = box("stsc", new byte[4], int32(1), int32(1), int32(1), int32(1));
        byte[] stsz = box("stsz", new byte[4], int32(2), int32(1));
        // track 2 holds chapter titles, as track 3 says after it; track 4 is a subtitle track
        byte[] video = box("trak", box("tkhd", new byte[12], int32(3), new byte[4]), box("tref", box("chap", int32(2))),
            box("mdia", box("mdhd", new byte[12], int32(1000), int32(0), new byte[4]), box("hdlr", new byte[8], ascii("vide"), new byte[13])));
        byte[] probe = box("moov", textTrak(2, null, stts, stsc, stsz, stco(0)), video, textTrak(4, null, stts, stsc, stsz, stco(0)));
        int data = probe.length + 8;
        byte[] file = join(box("moov", textTrak(2, null, stts, stsc, stsz, stco(data)), video, textTrak(4, null, stts, stsc, stsz, stco(data + 2))),
            box("mdat", ascii("chsu")));
        TextRecorder recorder = new TextRecorder();
        read(file, recorder, new ArrayList<String>());
        assertEquals(Collections.singletonList("4:0@0+1000=su"), recorder.samples);
    }

    @Test
    public void testTablesThatClaimMoreThanTheyHold() throws Exception
    {
        byte[] stts = box("stts", new byte[4], int32(999), int32(3), int32(10));
        byte[] stsc = box("stsc", new byte[4], int32(999), int32(1), int32(3), int32(1));
        byte[] stsz = box("stsz", new byte[4], int32(0), int32(1000000000), int32(2), int32(3), int32(1));
        byte[] probe = box("moov", textTrak(3, null, stts, stsc, stsz, box("stco", new byte[4], int32(999), int32(0))));
        byte[] file = join(box("moov", textTrak(3, null, stts, stsc, stsz, box("stco", new byte[4], int32(999), int32(probe.length + 8)))),
            box("mdat", ascii("aabbbc")));
        TextRecorder recorder = new TextRecorder();
        List<String> errors = new ArrayList<String>();
        read(file, recorder, errors);
        assertEquals(Arrays.asList("3:0@0+10=aa", "3:1@10+10=bbb", "3:2@20+10=c"), recorder.samples);
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void testRunDataOffsetIsRelativeToTheFragmentBase() throws Exception
    {
        byte[] moov = box("moov", textTrak(2, null), box("mvex", box("trex", new byte[4], int32(2), int32(1), int32(1000), int32(2), int32(0))));
        // tfhd: track 2 with an explicit base 4 bytes before the sample; trun: data offset 4, one sample of the default size
        byte[] probe = moof(box("traf", box("tfhd", new byte[] {0, 0, 0, 1}, int32(2), int64(0)), box("trun", new byte[] {0, 0, 0, 1}, int32(1), int32(4))));
        long sample = moov.length + probe.length + 8;
        byte[] file = join(moov, moof(box("traf", box("tfhd", new byte[] {0, 0, 0, 1}, int32(2), int64(sample - 4)),
            box("trun", new byte[] {0, 0, 0, 1}, int32(1), int32(4)))), box("mdat", ascii("hi")));
        TextRecorder recorder = new TextRecorder();
        List<String> errors = new ArrayList<String>();
        read(file, recorder, errors);
        assertEquals(Collections.singletonList("2:0@0+1000=hi"), recorder.samples);
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test(timeout = 10000)
    public void testHugeRunsOfOtherTracksAreNotWalked() throws Exception
    {
        byte[] moov = box("moov", box("trak", box("tkhd", new byte[12], int32(1), new byte[4])), textTrak(2, null),
            box("mvex", box("trex", new byte[4], int32(1), int32(1), int32(1), int32(2), int32(0)),
                box("trex", new byte[4], int32(2), int32(1), int32(1000), int32(2), int32(0))));
        // 200 runs of 4 billion default-sized samples of track 1, then one sample of track 2 at the moof
        byte[] huge = box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(1)), box("trun", new byte[4], int32(0xFFFFFFFF)));
        byte[][] runs = new byte[201][];
        Arrays.fill(runs, 0, 200, huge);
        runs[200] = box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)), box("trun", new byte[] {0, 0, 0, 1}, int32(1), int32(0)));
        byte[] probe = moof(join(runs));
        runs[200] = box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)), box("trun", new byte[] {0, 0, 0, 1}, int32(1), int32(probe.length + 8)));
        byte[] file = join(moov, moof(join(runs)), box("mdat", ascii("ok")));
        TextRecorder recorder = new TextRecorder();
        read(file, recorder, new ArrayList<String>());
        assertEquals(Collections.singletonList("2:0@0+1000=ok"), recorder.samples);
    }

    @Test
    public void testFragmentAfterADamagedOneIsSkipped() throws Exception
    {
        byte[] moov = box("moov", box("trak", box("tkhd", new byte[12], int32(1), new byte[4])), textTrak(2, null),
            box("mvex", box("trex", new byte[4], int32(2), int32(1), int32(1000), int32(2), int32(0))));
        // track 1's tfhd promises a base offset it does not hold; track 2's traf has no base of its own
        byte[] damaged = moof(join(box("traf", box("tfhd", new byte[] {0, 0, 0, 1}, int32(1))),
            box("traf", box("tfhd", new byte[4], int32(2)), box("trun", new byte[4], int32(1)))));
        byte[] probe = moof(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)), box("trun", new byte[] {0, 0, 0, 1}, int32(1), int32(0))));
        byte[] later = moof(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)), box("trun", new byte[] {0, 0, 0, 1}, int32(1), int32(probe.length + 8))));
        byte[] file = join(moov, damaged, box("mdat", ascii("xx")), later, box("mdat", ascii("ok")));
        TextRecorder recorder = new TextRecorder();
        List<String> errors = new ArrayList<String>();
        read(file, recorder, errors);
        assertEquals(Collections.singletonList("2:0@0+1000=ok"), recorder.samples);
        assertTrue(errors.toString(), errors.toString().contains("follows a damaged track fragment"));
    }

    @Test
    public void testFragmentWithoutHeaderIsReportedOnce() throws Exception
    {
        byte[] moov = box("moov", textTrak(2, null), box("mvex", box("trex", new byte[4], int32(2), int32(1), int32(1000), int32(2), int32(0))));
        byte[] trun = box("trun", new byte[4], int32(1));
        byte[] file = join(moov, moof(box("traf", trun, trun)), box("mdat", ascii("xx")));
        List<String> errors = new ArrayList<String>();
        read(file, new TextRecorder(), errors);
        assertEquals(Collections.singletonList("Track fragment without a 'tfhd' before its runs; its data cannot be placed"), errors);
    }

    @Test
    public void testFragmentDefaultsBeforeTheirTrackAreKept() throws Exception
    {
        byte[] moov = box("moov", box("mvex", box("trex", new byte[4], int32(2), int32(1), int32(1000), int32(2), int32(0))), textTrak(2, null));
        byte[] probe = moof(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)), box("trun", new byte[] {0, 0, 0, 1}, int32(1), int32(0))));
        byte[] file = join(moov, moof(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)),
            box("trun", new byte[] {0, 0, 0, 1}, int32(1), int32(probe.length + 8)))), box("mdat", ascii("hi")));
        TextRecorder recorder = new TextRecorder();
        List<String> errors = new ArrayList<String>();
        read(file, recorder, errors);
        assertEquals(Collections.singletonList("2:0@0+1000=hi"), recorder.samples);
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void testRunWithoutSampleCountUnplacesWhatFollows() throws Exception
    {
        assertUnplaced(box("trun", new byte[4]));
    }

    @Test
    public void testRunShorterThanItsSampleCountUnplacesWhatFollows() throws Exception
    {
        // explicit sizes for five samples that are not there, then a run that would place the next fragment again
        assertUnplaced(box("trun", new byte[] {0, 0, 2, 0}, int32(5)), box("trun", new byte[4], int32(1)));
    }

    /** Track 1, which no reader accepts, has damaged {@code runs}; the fragment of track 2 after it has no base of its own. */
    private static void assertUnplaced(byte[]... runs) throws Exception
    {
        byte[] moov = box("moov", box("trak", box("tkhd", new byte[12], int32(1), new byte[4])), textTrak(2, null),
            box("mvex", box("trex", new byte[4], int32(1), int32(1), int32(1), int32(2), int32(0)),
                box("trex", new byte[4], int32(2), int32(1), int32(1000), int32(2), int32(0))));
        byte[] damaged = moof(join(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(1)), join(runs)),
            box("traf", box("tfhd", new byte[4], int32(2)), box("trun", new byte[4], int32(1)))));
        TextRecorder recorder = new TextRecorder();
        List<String> errors = new ArrayList<String>();
        read(join(moov, damaged, box("mdat", ascii("xx"))), recorder, errors);
        assertTrue(recorder.samples.toString(), recorder.samples.isEmpty());
        assertTrue(errors.toString(), errors.toString().contains("follows a damaged track fragment"));
        assertFalse(errors.toString(), errors.toString().contains("not read"));
    }

    @Test
    public void testCappedRunsWithSampleFieldsAreReported() throws Exception
    {
        byte[] moov = box("moov", textTrak(2, null));
        byte[] probe = moof(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)),
            box("trun", new byte[] {0, 0, 2, 1}, int32(3), int32(0), int32(1), int32(1), int32(1))));
        byte[] file = join(moov, moof(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)),
            box("trun", new byte[] {0, 0, 2, 1}, int32(3), int32(probe.length + 8), int32(1), int32(1), int32(1)))), box("mdat", ascii("abc")));
        TextRecorder recorder = new TextRecorder();
        List<String> errors = new ArrayList<String>();
        new IsoBoxReaders(PLAIN, Collections.singletonList(IsoSamples.readers(recorder, 2)))
            .read(new IsoBoxIterator(new ByteArrayInputStream(file)), IsoBoxContext.root(new Metadata(), collect(errors)));
        assertEquals(Arrays.asList("2:0@0+0=a", "2:1@0+0=b"), recorder.samples);
        assertEquals(Collections.singletonList("Track 2 has more than 2 samples; the rest are not read"), errors);
    }

    @Test
    public void testSampleAtTheLargestOffsetIsReportedAsNotRead() throws Exception
    {
        byte[] stsc = box("stsc", new byte[4], int32(1), int32(1), int32(1), int32(1));
        byte[] stsz = box("stsz", new byte[4], int32(0), int32(1), int32(0));
        byte[] co64 = box("co64", new byte[4], int32(1), int64(Long.MAX_VALUE));
        byte[] file = join(box("moov", textTrak(3, null, stsc, stsz, co64)), box("mdat", ascii("xx")));
        TextRecorder recorder = new TextRecorder();
        List<String> errors = new ArrayList<String>();
        new IsoBoxReaders(PLAIN, Collections.singletonList(IsoSamples.readers(recorder, 100)))
            .read(new ByteArrayInputStream(file), IsoBoxContext.root(new Metadata(), collect(errors)));
        assertTrue(recorder.samples.isEmpty());
        assertEquals(1, errors.size());
        assertTrue(errors.toString(), errors.get(0).startsWith("1 range of data (0 bytes, from input offset " + Long.MAX_VALUE + ") not read"));
    }

    @Test
    public void testSampleThatEndsPastTheLargestOffsetIsReported() throws Exception
    {
        byte[] stsc = box("stsc", new byte[4], int32(1), int32(1), int32(1), int32(1));
        byte[] stsz = box("stsz", new byte[4], int32(2), int32(1));
        byte[] co64 = box("co64", new byte[4], int32(1), int64(Long.MAX_VALUE));
        byte[] file = join(box("moov", textTrak(3, null, stsc, stsz, co64)), box("mdat", ascii("xx")));
        TextRecorder recorder = new TextRecorder();
        List<String> errors = new ArrayList<String>();
        read(file, recorder, errors);
        assertTrue(recorder.samples.isEmpty());
        assertEquals(Collections.singletonList("Range of 2 bytes at input offset " + Long.MAX_VALUE + " is not valid; not read"), errors);
    }

    @Test
    public void testSeveralSampleReadersEachGetTheirTracks() throws Exception
    {
        byte[] stts = box("stts", new byte[4], int32(1), int32(1), int32(1000));
        byte[] one = box("stsc", new byte[4], int32(1), int32(1), int32(1), int32(1));
        byte[] two = box("stsz", new byte[4], int32(2), int32(1));
        byte[] probe = box("moov", trak("meta", "mebx", stsc(), stsz(), stco(0, 0)), textTrak(4, null, stts, one, two, stco(0)));
        int data = probe.length + 8;
        byte[] file = join(box("moov", trak("meta", "mebx", stsc(), stsz(), stco(data, data + 9)), textTrak(4, null, stts, one, two, stco(data + 10))),
            box("mdat", ascii("aabbbXXXXcsu")));
        Recorder first = new Recorder();
        Recorder second = new Recorder();
        TextRecorder text = new TextRecorder();
        List<String> errors = new ArrayList<String>();
        new IsoBoxReaders(PLAIN, Collections.singletonList(IsoSamples.readers(Arrays.asList(first, second, text), 100)))
            .read(new IsoBoxIterator(new ByteArrayInputStream(file)), IsoBoxContext.root(new Metadata(), collect(errors)));
        assertEquals(Arrays.asList("0:0=aa", "0:1=bbb", "0:2=c"), first.samples);
        assertEquals(first.samples, second.samples);
        assertEquals(Collections.singletonList("4:0@0+1000=su"), text.samples);
        assertTrue(errors.toString(), errors.isEmpty());
    }

    /** Reads the text tracks, with each sample's decoding and presentation time. */
    private static final class TimeRecorder implements IsoSamples.SampleReader
    {
        final List<String> samples = new ArrayList<String>();

        @Override
        public boolean accepts(@NotNull IsoSamples.Track track)
        {
            return "tx3g".equals(track.getFormat());
        }

        @Override
        public void readSample(@NotNull IsoBoxContext file, @NotNull IsoSamples.Track track, @NotNull IsoSamples.Sample sample, @NotNull SequentialReader data) throws IOException
        {
            samples.add(sample.getTime() + "->" + sample.getPresentationTime() + "=" + data.getString((int) sample.getSize()));
        }
    }

    private static byte[] mvhd(int timescale)
    {
        return box("mvhd", new byte[4], int32(0), int32(0), int32(timescale), int32(0));
    }

    @Test
    public void testPresentationTimeFollowsTheEditList() throws Exception
    {
        // an empty edit of 880 movie ticks, then one tick of the media from its start
        long[] edits = {880, -1, 1, 0};
        assertEquals(880, IsoSamples.Edits.resolve(edits, 600, 600).presentationTime(0));
        assertEquals(-1, IsoSamples.Edits.resolve(edits, 600, 600).presentationTime(1));
        // the movie's time scale differs from the track's: 880 ticks of 1000 a second are 528 of 600
        assertEquals(528, IsoSamples.Edits.resolve(edits, 600, 1000).presentationTime(0));
        // an edit starting inside the media advances the samples after it; those before it are not presented
        IsoSamples.Edits resolved = IsoSamples.Edits.resolve(new long[] {0, 300}, 600, 600);
        assertEquals(-1, resolved.presentationTime(100));
        assertEquals(50, resolved.presentationTime(350));
        // a segment duration of 0 runs to the end
        resolved = IsoSamples.Edits.resolve(new long[] {100, 0, 0, 100}, 600, 600);
        assertEquals(99, resolved.presentationTime(99));
        assertEquals(100 + 5000, resolved.presentationTime(5100));
        assertEquals(-1, resolved.presentationTime(-1));
        // an unknown time scale leaves the durations as they are
        assertEquals(880, IsoSamples.Edits.resolve(edits, 0, 1000).presentationTime(0));
        assertEquals(880, IsoSamples.Edits.resolve(edits, 600, 0).presentationTime(0));
    }

    @Test
    public void testEditBoundariesAreNotRounded() throws Exception
    {
        // one movie tick of 1000 a second is 0.6 track ticks of 600: it ends there, and is not taken for "to the end"
        IsoSamples.Edits resolved = IsoSamples.Edits.resolve(new long[] {1, 0, 5, 100}, 600, 1000);
        assertEquals(0, resolved.presentationTime(0));
        assertEquals(-1, resolved.presentationTime(1));
        assertEquals(0, resolved.presentationTime(100));
        // five movie ticks are three track ticks
        assertEquals(2, resolved.presentationTime(102));
        assertEquals(-1, resolved.presentationTime(103));
        // an empty edit shorter than a track tick does not end the list
        assertEquals(0, IsoSamples.Edits.resolve(new long[] {1, -1, 0, 0}, 600, 1000).presentationTime(0));
        // two empty edits of 3 movie ticks delay by 3.6 track ticks together, not by twice 1.8
        assertEquals(3, IsoSamples.Edits.resolve(new long[] {3, -1, 3, -1, 0, 0}, 600, 1000).presentationTime(0));
        // seven movie ticks are 4.2 track ticks: the fifth is still inside
        resolved = IsoSamples.Edits.resolve(new long[] {7, 0}, 600, 1000);
        assertEquals(4, resolved.presentationTime(4));
        assertEquals(-1, resolved.presentationTime(5));
    }

    @Test
    public void testTheFirstEditThatHoldsASampleCounts() throws Exception
    {
        // the same media twice
        IsoSamples.Edits resolved = IsoSamples.Edits.resolve(new long[] {100, 0, 100, 0}, 600, 600);
        assertEquals(50, resolved.presentationTime(50));
        // the later part of the media first
        resolved = IsoSamples.Edits.resolve(new long[] {100, 100, 100, 0}, 600, 600);
        assertEquals(50, resolved.presentationTime(150));
        assertEquals(150, resolved.presentationTime(50));
        // edits that overlap in part, and one inside both
        resolved = IsoSamples.Edits.resolve(new long[] {100, 50, 100, 0, 1000, 20}, 600, 600);
        assertEquals(120, resolved.presentationTime(20));
        assertEquals(10, resolved.presentationTime(60));
        assertEquals(70, resolved.presentationTime(120));
        assertEquals(200 + 130, resolved.presentationTime(150));
        assertEquals(200 + 999, resolved.presentationTime(1019));
        assertEquals(-1, resolved.presentationTime(1020));
    }

    @Test
    public void testEditListsWithValuesOutOfRangePresentNothing() throws Exception
    {
        // a segment duration that does not fit a signed 64-bit number
        assertEquals(-1, IsoSamples.Edits.resolve(new long[] {-5, -1, 0, 0}, 600, 600).presentationTime(0));
        // edits that add up past the largest time
        assertEquals(-1, IsoSamples.Edits.resolve(new long[] {Long.MAX_VALUE, -1, Long.MAX_VALUE, -1, 0, 0}, 600, 600).presentationTime(0));
        // a sample whose distance into its edit passes the largest time
        assertEquals(-1, IsoSamples.Edits.resolve(new long[] {10, -1, 0, 0}, 600, 600).presentationTime(Long.MAX_VALUE));
        // a time scale that takes the duration past the largest time
        assertEquals(-1, IsoSamples.Edits.resolve(new long[] {Long.MAX_VALUE / 2, -1, 0, 0}, Integer.MAX_VALUE, 1).presentationTime(0));
    }

    @Test
    public void testLargeDurationsAreScaledExactly() throws Exception
    {
        // the largest durations keep their value between equal time scales
        long[] edits = {Long.MAX_VALUE - 1, -1, 0, 0};
        assertEquals(Long.MAX_VALUE - 1, IsoSamples.Edits.resolve(edits, 600, 600).presentationTime(0));
        // 2^62 + 1 at three halves of the time scale is 1.5 * 2^62 + 1.5: a double would lose the last digits
        edits = new long[] {(1L << 62) + 1, -1, 0, 0};
        assertEquals(3 * (1L << 61) + 1, IsoSamples.Edits.resolve(edits, 3, 2).presentationTime(0));
        // an edit as long as the largest duration holds the largest time
        IsoSamples.Edits resolved = IsoSamples.Edits.resolve(new long[] {Long.MAX_VALUE, 10}, 600, 600);
        assertEquals(Long.MAX_VALUE - 10, resolved.presentationTime(Long.MAX_VALUE));
    }

    @Test(timeout = 20000)
    public void testLongEditListsAreResolvedOnce() throws Exception
    {
        // short edits spread over the media, then as many that span them all: each of the
        // latter finds everything taken; then every sample is looked up
        int count = 1 << 16;
        long[] edits = new long[count * 2];
        for (int i = 0; i < count / 2; i++) {
            edits[i * 2] = 1;
            edits[i * 2 + 1] = 10L * (count / 2 - i);
        }
        for (int i = count / 2; i < count; i++) {
            edits[i * 2] = 20L * count;
            edits[i * 2 + 1] = 1;
        }
        IsoSamples.Edits resolved = IsoSamples.Edits.resolve(edits, 600, 600);
        long presented = 0;
        for (int repeat = 0; repeat < 16; repeat++) {
            for (int time = 0; time < count; time++) {
                if (resolved.presentationTime(20L * count + 5 + time) != -1)
                    presented++;
            }
        }
        assertEquals(0, presented);
        // the short edit at media time 10 is the last of them, the first spanning edit follows it
        assertEquals(count / 2 - 1, resolved.presentationTime(10));
        assertEquals(count / 2 + 10, resolved.presentationTime(11));
    }

    @Test
    public void testCompositionTimesPastTheLargestTimeAreNotPresented() throws Exception
    {
        byte[] moov = box("moov", textTrak(2, null), box("mvex", box("trex", new byte[4], int32(2), int32(1), int32(10), int32(1), int32(0))));
        byte[] tfdt = box("tfdt", new byte[] {1, 0, 0, 0}, int64(Long.MAX_VALUE));
        byte[] probe = moof(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)), tfdt,
            box("trun", new byte[] {0, 0, 8, 1}, int32(1), int32(0), int32(1))));
        byte[] fragment = moof(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)), tfdt,
            box("trun", new byte[] {0, 0, 8, 1}, int32(1), int32(probe.length + 8), int32(1))));
        TimeRecorder recorder = new TimeRecorder();
        List<String> errors = new ArrayList<String>();
        read(join(moov, fragment, box("mdat", ascii("a"))), recorder, errors);
        assertEquals(Collections.singletonList(Long.MAX_VALUE + "->-1=a"), recorder.samples);
    }

    @Test
    public void testSamplesCarryTheirPresentationTime() throws Exception
    {
        // the movie at 500 ticks a second, the track at 1000; an empty edit of 150 movie ticks before the media: 300 track ticks
        byte[] elst = box("elst", new byte[4], int32(2), int32(150), int32(-1), int32(0x10000), int32(0), int32(0), int32(0x10000));
        byte[] stts = box("stts", new byte[4], int32(1), int32(2), int32(10));
        // composition offsets of version 1: the first sample is presented 5 ticks after decoding, the second 2 before
        byte[] ctts = box("ctts", new byte[] {1, 0, 0, 0}, int32(2), int32(1), int32(5), int32(1), int32(-2));
        byte[] stsc = box("stsc", new byte[4], int32(1), int32(1), int32(2), int32(1));
        byte[] stsz = box("stsz", new byte[4], int32(0), int32(2), int32(2), int32(3));
        byte[] probe = box("moov", mvhd(500), textTrak(1, box("edts", elst), stts, ctts, stsc, stsz, stco(0)));
        byte[] moov = box("moov", mvhd(500), textTrak(1, box("edts", elst), stts, ctts, stsc, stsz, stco(probe.length + 8)));
        TimeRecorder recorder = new TimeRecorder();
        List<String> errors = new ArrayList<String>();
        read(join(moov, box("mdat", ascii("aabbb"))), recorder, errors);
        assertEquals(Arrays.asList("0->305=aa", "10->308=bbb"), recorder.samples);
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void testSamplesWithoutEditListOrOffsetsArePresentedAsDecoded() throws Exception
    {
        byte[] stts = box("stts", new byte[4], int32(1), int32(2), int32(10));
        byte[] stsc = box("stsc", new byte[4], int32(1), int32(1), int32(2), int32(1));
        byte[] stsz = box("stsz", new byte[4], int32(0), int32(2), int32(2), int32(3));
        // an edit list without entries is no edit list
        byte[] elst = box("elst", new byte[4], int32(0));
        byte[] probe = box("moov", mvhd(500), textTrak(1, box("edts", elst), stts, stsc, stsz, stco(0)));
        byte[] moov = box("moov", mvhd(500), textTrak(1, box("edts", elst), stts, stsc, stsz, stco(probe.length + 8)));
        TimeRecorder recorder = new TimeRecorder();
        List<String> errors = new ArrayList<String>();
        read(join(moov, box("mdat", ascii("aabbb"))), recorder, errors);
        assertEquals(Arrays.asList("0->0=aa", "10->10=bbb"), recorder.samples);
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void testSamplesOfTrackRunsCarryTheirPresentationTime() throws Exception
    {
        // an edit list of version 1 that starts 4 ticks into the media and runs to the end, as fragmented files have it
        byte[] elst = box("elst", new byte[] {1, 0, 0, 0}, int32(1), int64(0), int64(4), int32(0x10000));
        byte[] moov = box("moov", mvhd(1000), textTrak(2, box("edts", elst)),
            box("mvex", box("trex", new byte[4], int32(2), int32(1), int32(10), int32(1), int32(0))));
        // a run of version 1 with a data offset and signed composition offsets: 4, -2 and 14
        byte[] probe = moof(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)),
            box("trun", new byte[] {1, 0, 8, 1}, int32(3), int32(0), int32(4), int32(-2), int32(14))));
        byte[] fragment = moof(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)),
            box("trun", new byte[] {1, 0, 8, 1}, int32(3), int32(probe.length + 8), int32(4), int32(-2), int32(14))));
        TimeRecorder recorder = new TimeRecorder();
        List<String> errors = new ArrayList<String>();
        read(join(moov, fragment, box("mdat", ascii("abc"))), recorder, errors);
        // composed at 4, 8 and 34: the second lies in the edit too, 4 ticks in
        assertEquals(Arrays.asList("0->0=a", "10->4=b", "20->30=c"), recorder.samples);
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void testUnsignedCompositionOffsetsOfVersion0() throws Exception
    {
        byte[] moov = box("moov", textTrak(2, null), box("mvex", box("trex", new byte[4], int32(2), int32(1), int32(10), int32(1), int32(0))));
        byte[] probe = moof(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)),
            box("trun", new byte[] {0, 0, 8, 1}, int32(1), int32(0), int32(-2))));
        byte[] fragment = moof(box("traf", box("tfhd", new byte[] {0, 2, 0, 0}, int32(2)),
            box("trun", new byte[] {0, 0, 8, 1}, int32(1), int32(probe.length + 8), int32(-2))));
        TimeRecorder recorder = new TimeRecorder();
        List<String> errors = new ArrayList<String>();
        read(join(moov, fragment, box("mdat", ascii("a"))), recorder, errors);
        assertEquals(Collections.singletonList("0->4294967294=a"), recorder.samples);
        assertTrue(errors.toString(), errors.isEmpty());
    }

    private static byte[] moof(byte[] trafs)
    {
        return box("moof", box("mfhd", new byte[4], int32(1)), trafs);
    }

    /** A text track with {@code tx3g} samples, an English 1000 Hz {@code mdhd} and {@code tables}. */
    private static byte[] textTrak(int id, byte[] tref, byte[]... tables)
    {
        byte[] mdhd = box("mdhd", new byte[12], int32(1000), int32(0), new byte[] {(byte) (ENG >> 8), (byte) ENG}, new byte[2]);
        byte[] hdlr = box("hdlr", new byte[8], ascii("text"), new byte[13]);
        byte[] stsd = box("stsd", new byte[4], int32(1), box("tx3g", new byte[8]));
        return box("trak", box("tkhd", new byte[12], int32(id), new byte[4]), tref == null ? new byte[0] : tref,
            box("mdia", mdhd, hdlr, box("minf", box("stbl", stsd, join(tables)))));
    }

    private static byte[] stco(int offset)
    {
        return box("stco", new byte[4], int32(1), int32(offset));
    }

    private static byte[] int64(long value)
    {
        return join(int32((int) (value >> 32)), int32((int) value));
    }

    private static void read(byte[] file, IsoSamples.SampleReader reader, List<String> errors)
    {
        new IsoBoxReaders(PLAIN, Collections.singletonList(IsoSamples.readers(reader, 100)))
            .read(new IsoBoxIterator(new ByteArrayInputStream(file)), IsoBoxContext.root(new Metadata(), collect(errors)));
    }

    /**
     * A video track without samples, then a {@code mebx} track with samples "aa" and "bbb" in a
     * first chunk and "c" in a second, with 4 bytes of other data between the chunks.
     */
    private static byte[] file(boolean mdatFirst)
    {
        byte[] data = ascii("aabbbXXXXc");
        int mdatPayload = mdatFirst ? 8 : 0;
        byte[] video = trak("vide", "avc1", new byte[0], new byte[0], new byte[0]);
        byte[] probe = box("moov", video, trak("meta", "mebx", stsc(), stsz(), stco(0, 0)));
        if (!mdatFirst)
            mdatPayload = probe.length + 8;
        byte[] moov = box("moov", video, trak("meta", "mebx", stsc(), stsz(), stco(mdatPayload, mdatPayload + 9)));
        byte[] mdat = box("mdat", data);
        return mdatFirst ? join(mdat, moov) : join(moov, mdat);
    }

    private static byte[] trak(String handler, String format, byte[] stsc, byte[] stsz, byte[] stco)
    {
        byte[] hdlr = box("hdlr", new byte[8], ascii(handler), new byte[13]);
        byte[] stsd = box("stsd", new byte[4], int32(1), box(format, new byte[8]));
        return box("trak", box("mdia", hdlr, box("minf", box("stbl", stsd, stsc, stsz, stco))));
    }

    private static byte[] stsc()
    {
        return box("stsc", new byte[4], int32(2), int32(1), int32(2), int32(1), int32(2), int32(1), int32(1));
    }

    private static byte[] stsz()
    {
        return box("stsz", new byte[4], int32(0), int32(3), int32(2), int32(3), int32(1));
    }

    private static byte[] stco(int first, int second)
    {
        return box("stco", new byte[4], int32(2), int32(first), int32(second));
    }

    private static IsoBoxContext.ErrorHandler collect(final List<String> errors)
    {
        return new IsoBoxContext.ErrorHandler()
        {
            @Override
            public void error(@Nullable IsoBox box, @NotNull String message, @Nullable IOException cause)
            {
                errors.add(message);
            }
        };
    }

    private static byte[] box(String type, byte[]... payload)
    {
        byte[] content = join(payload);
        return join(int32(8 + content.length), ascii(type), content);
    }

    private static byte[] int32(int value)
    {
        return new byte[] {(byte) (value >> 24), (byte) (value >> 16), (byte) (value >> 8), (byte) value};
    }

    private static byte[] ascii(String value)
    {
        return value.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] join(byte[]... parts)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts)
            out.write(part, 0, part.length);
        return out.toByteArray();
    }
}
