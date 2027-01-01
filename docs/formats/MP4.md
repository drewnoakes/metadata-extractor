# ISO base media / MP4

MP4 uses a hierarchy of boxes. Boxes share a size/type header; their remaining
layout depends on the box type. A box may contain data or child boxes. Metadata
interpretation can depend on the enclosing handler, so a matching four-character
code alone is not enough to identify a payload's meaning.

## Implementation mapping

- Java: `Source/com/drew/imaging/mp4/Mp4MetadataReader.java` reads boxes with box
  readers registered by path, on the shared box iterator and box readers in
  `Source/com/drew/imaging/isobmff/`. Directories are in
  `Source/com/drew/metadata/mp4/`. The registered paths choose which boxes and
  containers are read; the handler type of a track controls media parsing.
  The same readers read [QuickTime](QUICKTIME.md) files.
  `Mp4MetadataReader.readMetadata(IsoInput)` takes a stream, a file, or a
  `RandomAccessReader`; `ImageMetadataReader.readMetadata(File)` reads MP4 as a
  file. Sample data that `IsoSamples` asks for from an `mdat` before `moov` is
  read by position from a file, each sample up to
  `IsoBoxReaders.DEFAULT_MAX_BUFFERED_PAYLOAD` (64 MiB), and from a stream only
  while the top-level boxes before `moov` fit that limit together. Either way
  the samples are handed over in input order, also when `moov` lies between
  two `mdat` boxes, and a reader that stops the walk gets no further samples. A
  file that ends inside a box is read like a stream that does: what the box
  holds up to there is read, and the end is reported. That also holds for a box
  kept in memory, which gives the samples it holds.
- .NET: MP4 metadata is read by
  `MetadataExtractor/Formats/QuickTime/QuickTimeMetadataReader.cs`.
  `MetadataExtractor/Formats/Iso14496/` contains box infrastructure used by the
  HEIF reader. It is not a separate equivalent of Java's MP4 metadata package.

This is an intentional implementation-layout difference, not evidence that a
particular metadata feature is missing. Supported tags, media properties, box
boundary handling, and resource limits must be compared individually.
No exhaustive MP4 feature-parity check is implied by this documentation migration.

## Java implementation

The MP4 reader is a set of box readers registered by path (`ftyp`, `moov/mvhd`,
`moov/trak/tkhd`, `moov/trak/mdia/hdlr`, `moov/trak/mdia/minf/stbl/stsd`, ...),
published as `Mp4MetadataReader.ALL_READERS`; callers can pass them together with
readers of their own to `Mp4MetadataReader.readMetadata(InputStream, Iterable)`,
or compile them once with `Mp4MetadataReader.compile` and read each file with
`IsoBoxReaders.read` from a file context made by `Mp4MetadataReader.newRoot`,
which can hold per-file state and an error handler of their own.
`Mp4MetadataReader.prepare` adds the MP4 directory to a file context made for
another format. `USER_DATA_READER`, which reads location, title, comment and
`Xtra` values from `udta`, can be left out or replaced.

The MP4 layout is the standard ISO layout (`IsoStandardLayout`) with QuickTime's
deviations: a `meta` box without a FullBox header, its `keys` box, and sound
descriptions of version 1 and 2. A `meta` box is found in both forms, so the
layout looks at its first four bytes wherever the box is: version and flags of a
FullBox are 0, the size of a first child box is not. The walk descends only into
containers on the way to a registered path and skips everything else unread. A
box is read where its path says it is: an `hdlr` or `minf` box outside
`moov/trak/mdia` does not start a media directory. A box with several readers is
read into memory once, up to 64 MiB by default
(`IsoBoxReaders.DEFAULT_MAX_BUFFERED_PAYLOAD`);
`IsoBoxReaders.withMaxBufferedPayload` gives a compiled walk another limit. The
limit also holds for a reader that takes a payload whole
(`IsoBoxContext.payloadBytes`), as the `uuid` reader does: a larger box is
reported and not read. A reader that streams (`IsoBoxContext.payload`) reads a
payload of any size. A walk
reports at most 100 problems per file (`IsoBoxContext.MAX_ERRORS`); one notice
then says that the rest are dropped.
[Canon CR3](CR3.md) describes the limits and end-of-input behavior of the shared
box iterator.

File-level values are stored in `Mp4Directory`. Each track whose `hdlr` handler
type is `soun`, `vide`, `hint`, `text` or `meta`, or QuickTime's `tmcd`, `sbtl`
or `musi`, gets one media directory of the matching type (`Mp4SoundDirectory`,
`Mp4VideoDirectory`, `Mp4HintDirectory`, `Mp4TextDirectory`, `Mp4MetaDirectory`,
`Mp4TimecodeDirectory`, `Mp4SubtitleDirectory`, `Mp4MusicDirectory`); tracks of
other handler types get none. Media header values are kept per track, so a track
without `mdhd` does not take the values of the track before it, and the track's
`mdhd` is applied whether it comes before or after its `hdlr`. The language of
`mdhd` is read as an ISO 639-2/T code (`Mp4MediaDirectory.TAG_LANGUAGE_CODE`)
from either of its two forms, which `IsoLanguageCode` decodes: three letters
packed into 15 bits, or, as QuickTime writes it, a Macintosh language code
below 0x400, where 0 is English and 11 Japanese. A field that names no
language is left out: an unassigned Macintosh code, 0x7FFF (unspecified), or
packed values that are not letters. Each `uuid` box at the top level, in `moov` or in
`trak` gets one `Mp4UuidBoxDirectory`.

## What Java reads from QuickTime's side of the format

MP4 and QuickTime files share these readers, so an MP4 file gets what a
QuickTime file gets:

- The shared Java `mvhd` reader decodes preferred volume as signed 8.8
  fixed-point (`0x0100` is full volume).
- `mvhd` fills `Mp4Directory` with QuickTime's preview, poster, selection and
  current times, which ISO/IEC 14496-12 leaves pre-defined. The video sample
  description gives `Mp4VideoDirectory` the vendor, temporal and spatial quality
  and color table ID, pre-defined in the ISO form too.
- A `meta` whose `hdlr` is `mdta` (keys and values) or `mdir` (an iTunes-style
  list), at the top level, under `moov`, `udta` or a track, gets a
  `QuickTimeMetadataDirectory` of `Source/com/drew/metadata/mov/metadata/`,
  also when none of its values has a tag. Value types read from `mdta`: UTF-8
  strings (1), JPEG, PNG and BMP data (13, 14, 27), signed integers of one to
  four or of eight bytes (21), unsigned integers of up to four bytes (22),
  32-bit floats (23), 64-bit floats (24), arrays of 32-bit integers (30), and
  the integers of one size each: signed of 8, 16, 32 and 64 bits (65, 66, 67,
  74) and unsigned of the same widths (75 to 78). An integer an `int` holds is
  set as one and a wider one as a `long`, which for type 78 holds the 64 bits.
  An integer of another size, and a value of the types 24 and 65 to 78 that is
  not as long as its type, is reported as an error.
- A key of `keys` without a tag, such as `com.android.version`, is
  kept by name in `QuickTimeMetadataDirectory.TAG_OTHER_KEYS`: a list of
  `KeyValuePair` in the order of the file, as `PngDirectory` keeps textual
  chunks, with the value as text. Only values that are text or a number are
  kept; a directory without such a key has no list.
  `QuickTimeMetadataDirectory.getKey(tag)` is the reverse of `getTagType(key)`,
  so that every value of the directory can be named as the file names it.
- The values of an iTunes-style list (`mdir`) are read by the same type
  indicator, so text is UTF-8 and a flag, count or ID with an integer type is a
  number (`cpil`, `tmpo`, `stik`, `plID` and others). Where the indicator is 0,
  the implicit type, the atom decides: `trkn` and `disk` are a number and a
  count as two integers, `gnre` is a genre number, the flag and ID atoms are an
  unsigned integer of up to four bytes, and anything else is text. `covr` is the
  bytes of the image whatever its indicator says. A value of a type that is not
  read is kept as the text of its bytes, as all values of such a list were
  before. `xid ` is the vendor identifier.
- String, image and variable-length array values larger than the walk's buffer
  limit are skipped with an error.
- `XMP_` wherever a file-level atom can be, including in top-level `udta`, adds
  an XMP directory; Canon's `CNTH` at those same paths gives `Mp4Directory` the
  date and time of its Exif thumbnail.
- Text, subtitle and timecode tracks get the values of QuickTime's sample
  descriptions (entries of the formats `text`, `tx3g` and `tmcd`; an entry of
  another format, such as `wvtt`, has other fields and is not read) and of the
  timecode media information atom (`tcmi`). The `tx3g` foreground color is
  stored as four unsigned 8-bit components in RGBA order.
- The movie of an Apple Live Photo gets a `QuickTimeLivePhotoDirectory` of
  `Source/com/drew/metadata/mov/metadata/` with the time of the still image in
  the movie, in seconds, as a rational. It comes from the timed metadata track
  (`hdlr` of `meta`) whose first `mebx` sample entry names the key
  `com.apple.quicktime.still-image-time`. That track holds one sample, and the
  empty edit its `edts/elst` starts with, in the time scale of `mvhd`, places
  the sample at the moment the photo was taken. Without an empty edit the photo
  is the first frame. A track with more than one sample, or an empty edit
  without a movie time scale, gives no time, and the first such track of a file
  is the one read. All of this lies in `moov`; the sample in `mdat`, whose
  still image time is only a marker, is not read. The photo's side of the pair
  is matched by the content identifier: `com.apple.quicktime.content.identifier`
  in the movie's `moov/meta` and tag 0x0011 of the Apple makernote in the HEIC
  or JPEG.
- `Mp4MetadataReader.LIVE_PHOTO_TRANSFORM_READER`, which is not among the
  default readers, reads that sample and adds what newer iOS versions write
  next to the marker to the Live Photo directory: the 3x3 transform from the
  video frame to the photo
  (`com.apple.quicktime.live-photo-still-image-transform`, nine doubles in row
  order) and the width and height the transform refers to
  (`...-transform-reference-dimensions`, two floats, kept as integers). A value
  of another size is left out. Pass the reader together with the default
  readers, which make the directory: alone it adds nothing. Apple writes `mdat`
  before `moov`, so from a stream the walk keeps `mdat` in memory up to the
  buffer limit and reports the sample as not read beyond it; a file is read by
  position. The reader asks for up to 16 samples of the track and uses the
  first.

The boxes inside the first sample entry of a sound or video track are read for
what they say about the stream. A sound track gets its maximum and average
bitrate from the `esds` decoder configuration (also when QuickTime nests it in
`wave`), a video track from `btrt`; a bitrate of 0 is left out. The lengths of
the ES_Descriptor, of its DecoderConfigDescriptor and of the descriptors that
follow in either are checked against the box and against each other. An `esds`
with a descriptor that does not fit, with a length that does not end after four
bytes, or that ends before its fields is reported and gives no bitrates.
A protected entry (`enca`, `encv`, `enct`, `encs`, `drms`, `drmi`) of any kind
of track is its own protection scheme
(`Mp4MediaDirectory.TAG_PROTECTION_SCHEME`). In a sound or video entry
`sinf/schm` names the scheme, such as `cenc` or `cbcs`, and the original format
from `sinf/frma` replaces the entry type in the format tags. A protected text or
system entry is not entered: where its boxes start depends on the original
format, which is only known from inside them. Further sample entries of a track
are not read.

The raw format tags (`Mp4SoundDirectory.TAG_AUDIO_FORMAT_RAW`,
`Mp4VideoDirectory.TAG_COMPRESSION_TYPE_RAW`) and the protection scheme hold the
four bytes of their code as four characters (ISO-8859-1). Their description is
the code itself when it is printable ASCII, and the hex of its bytes otherwise,
such as `0x00000000` for an entry type of four zero bytes.

The location in `udta/©xyz` is an ISO 6709 string. Its latitude and longitude
are read in all three forms, degrees (`+48.8577`), degrees and minutes
(`+4851.462`), and degrees, minutes and seconds (`+485127.72`), told apart by
the number of digits before the decimal marker, a point or a comma, and stored
in degrees. When the string has a third coordinate, `Mp4Directory.TAG_ALTITUDE`
holds it. Apple writes the same string as the value of the key
`com.apple.quicktime.location.ISO6709` of a `meta` with keys and values, and it
is read from there in the same way; the string itself stays in
`QuickTimeMetadataDirectory.TAG_LOCATION_ISO6709`. When a file has several
locations, the first with coordinates gives all three values and the others
are not read. `QuickTimeMetadataReader` gives these three values to no
directory, as the QuickTime directories have no tags for them.

## Java UUID payloads

Java dispatches recognized UUID-box payloads to its Exif, IPTC, Photoshop
image resource, and XMP readers.

## Java directory relationships

Media directories, `QuickTimeMetadataDirectory`, `QuickTimeLivePhotoDirectory`
and `Mp4UuidBoxDirectory` instances identify the file's `Mp4Directory` as their parent, when the file
context has one. Decoded Exif, IPTC,
Photoshop and XMP payloads inside a UUID retain that UUID directory as their
parent, preserving any deeper relationships. Separate extractions and sibling
tracks do not acquire parents from one another.

These links provide logical file-level grouping beneath an aggregate MP4
directory, not an exact box-containment tree or a directory for every ISO box.
They do not imply that .NET exposes the same directory types.

## Track samples (Java only)

`Source/com/drew/imaging/isobmff/IsoSamples.java` locates the samples of the
tracks a sample reader accepts, from the sample tables (`stsc`, `stsz`/`stz2`,
`stco`/`co64`, `stts`, `ctts`) and from the track runs of fragmented files. .NET
has no equivalent yet.

Each sample carries its decoding time and its presentation time, both in the
track's time scale. The presentation time is the decoding time plus the
composition offset (`ctts`, or the offset in a track run), with the track's edit
list (`edts/elst`) applied: an empty edit at the start delays the samples, an
edit that starts inside the media advances them, and a sample that no edit
presents has the presentation time -1. Segment durations are converted from the
movie's time scale (`mvhd`) to the track's exactly: an edit holds the media
times that lie less than its duration after its media time, and its samples
follow the summed durations of the edits before it, rounded down once. When
several edits hold a sample, the first in the list presents it. The list is
resolved once per track, so a sample finds its edit without walking the list. A
composition or presentation time that does not fit a signed 64-bit number is
-1 as well.

`Track.getSampleEntry()` gives a sample reader the track's first sample
description after its size, type and any 64-bit extended size, for what the
format keeps there and the samples need, such as the NAL length size in `avcC`
or the keys of a `mebx` entry. A zero-size entry is tolerated up to the end of
`stsd`, never past it. At most 64 KiB are kept, and only for a track a sample
reader accepts. Sample readers must treat the returned array as read-only.

Known limits:

- A track is identified by the format of its first sample description. The
  sample description index of `stsc`, `tfhd` and `trex` is not read, so samples
  that select another description of the track are handed over like the rest.
- The media rate of an edit is not applied.
- Composition offsets of version 0 are read as unsigned, as ISO/IEC 14496-12
  defines them.
- An edit list is read up to the same number of entries as the samples of a
  track.
- The number of samples read per track is capped by the caller; a capped track
  is reported as an error.

## References

- ISO/IEC 14496-12:2015, as cited by the original Java package documentation:
  [historical download](http://standards.iso.org/ittf/PubliclyAvailableStandards/c068960_ISO_IEC_14496-12_2015.zip)
  and [publicly available standards index](https://standards.iso.org/ittf/PubliclyAvailableStandards/index.html).
  Check which edition applies to the feature under investigation.
- [QuickTime media data structures](https://developer.apple.com/library/archive/documentation/QuickTime/QTFF/QTFFChap3/qtff3.html)
  provide related background, not a replacement for MP4's specification.
