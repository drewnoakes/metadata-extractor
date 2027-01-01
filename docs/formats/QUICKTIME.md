# QuickTime

QuickTime files contain a hierarchy of atoms. Atoms share a size/type header,
but their payloads depend on the atom type. An atom may be a leaf or a container.
Handler context matters: atoms with the same name may need different decoding
depending on their enclosing media or metadata handler.

## Implementation mapping

- Java: QuickTime files are read by the MP4 readers; see
  [ISO base media / MP4](MP4.md). `Source/com/drew/imaging/mp4/Mp4Readers.java`
  reads QuickTime's atoms into the directories of `Source/com/drew/metadata/mp4/`
  and into `QuickTimeMetadataDirectory` and `QuickTimeLivePhotoDirectory`.
  `Source/com/drew/imaging/quicktime/QuickTimeMetadataReader.java`, which
  `ImageMetadataReader` uses for files it detects as QuickTime, runs those
  readers and `QuickTimeDirectories` copies what they read into the directories
  of `Source/com/drew/metadata/mov/`, whose tags have the same names under other
  numbers, in the order the tags were set before. Tracks without a QuickTime
  directory (hint, timed metadata) are left out, and the video frame rate is
  computed from the first `stts` entry alone. A `uuid` box gets no directory of
  its own; the Exif, IPTC, Photoshop and XMP directories read from one are kept.
  The Live Photo directory is kept as it is, with the QuickTime directory as its
  parent.
  `Mp4MetadataReader` reads a QuickTime file into the MP4 directories.
- .NET: `MetadataExtractor/Formats/QuickTime/` uses callbacks for traversal and
  metadata extraction. This reader also handles MP4 metadata.

The Java reader layout is not a requirement for the .NET implementation.
Shared container terminology does not imply equivalent supported tags or media
properties. Compare those individually against the specification and identical
inputs before claiming a capability gap.

Java's file-type detector needs 12 bytes for an `ftyp` signature, including its
four-byte major brand. A classic QuickTime file without `ftyp` can be identified
from a recognized leading atom's eight-byte header.

## Directory relationships

Java's media and metadata handler directories identify the concrete QuickTime
directory whose handler selected them as their parent. Sibling tracks remain
siblings beneath that directory; unknown handler types do not create a
self-parent. These links provide logical file-level grouping beneath an
aggregate QuickTime directory, not an exact atom-containment tree. This does not
add a directory for every container atom or give Java the same directory layout
as .NET.

## Java-only behavior

- `QuickTimeMetadataReader.readMetadata(SequentialReader)` uses the same walk
  and buffering as its `InputStream` overload.
- `QuickTimeVideoDirectory` takes its frame rate from the first entry of `stts`,
  so a track that starts with an odd frame duration reports an odd rate;
  `Mp4VideoDirectory` averages over the media's duration.
- The end of the file is not reported as an error. Sizes that do not fit their
  container are, as described for the shared box iterator in
  [Canon CR3](CR3.md).

## References

- [QuickTime file format specification](https://developer.apple.com/library/archive/documentation/QuickTime/QTFF/)
- [Media data structures](https://developer.apple.com/library/archive/documentation/QuickTime/QTFF/QTFFChap3/qtff3.html)
- [Metadata atoms](https://developer.apple.com/library/archive/documentation/QuickTime/QTFF/Metadata/Metadata.html)

[ISO base media / MP4](MP4.md) describes the related box format, what is read from
QuickTime files, and the different Java/.NET package layouts.

[Canon CR3](CR3.md) describes the Canon-specific metadata also read by the .NET
QuickTime implementation.
