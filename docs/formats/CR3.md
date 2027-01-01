# Canon CR3

CR3 uses the ISO base media file format with Canon-specific UUID boxes containing
TIFF metadata, XMP, and embedded JPEG images. Read [ISO base media / MP4](MP4.md)
and [QuickTime](QUICKTIME.md) when changing shared box traversal.

## Metadata layout

The Canon main-metadata UUID (`85c0b687-820f-11e0-8111-f4ce462b6a48`) inside
`moov` contains:

| Box | Metadata |
| --- | --- |
| `CMT1` | Exif IFD0 |
| `CMT2` | Exif SubIFD |
| `CMT3` | Canon makernotes |
| `CMT4` | GPS |
| `CNCV` | Canon compressor version |
| `THMB` | Embedded thumbnail dimensions |

The top-level XMP UUID (`be7acfcb-97a9-42e8-9c71-999491e3afac`) contains an XMP
packet. The preview UUID (`eaf42b5e-1c98-4b88-b9fb-b7dc406e4d16`) has an
eight-byte preamble followed by a `PRVW` box containing preview dimensions.
Reading these dimensions does not extract the embedded JPEG images.

Each CMT box contains a self-contained TIFF byte stream. Both implementations
reuse their TIFF/Exif readers with the appropriate root directory rather than
implementing a separate CR3 TIFF decoder. Parsing is bounded to the CMT payload,
so TIFF offsets cannot escape into another box. TIFF and I/O failures are
reported while allowing subsequent metadata to be read.

## .NET implementation

`ImageMetadataReader` routes `FileType.Crx` to
`MetadataExtractor/Formats/QuickTime/QuickTimeMetadataReader.cs`. The existing
TIFF/Exif pipeline decodes CMT metadata into the corresponding Exif, Canon
makernote, and GPS directories; `XmpReader` decodes XMP.

`MetadataExtractor/Formats/Cr3/Cr3Directory.cs` exposes the compressor version
and thumbnail/preview dimensions. File-type brands remain in
`QuickTimeFileTypeDirectory`, preserving the existing .NET output.

Each CMT TIFF payload is buffered and parsed independently. TIFF offsets cannot
escape into another box, and per-block TIFF, I/O, and numeric-overflow failures
are reported without discarding subsequent metadata. CMT and compressor-version
payloads larger than `int.MaxValue` are skipped with an error. Thumbnail and
preview JPEG payloads are skipped rather than read into memory.

## Java implementation

Java uses a dedicated reader in `Source/com/drew/imaging/cr3/`, the shared box
iterator and box readers in `Source/com/drew/imaging/isobmff/`, and directories in
`Source/com/drew/metadata/cr3/`. `ImageMetadataReader` routes `FileType.Crx` to
`Cr3MetadataReader`. File-type brands, compressor version, and thumbnail/preview
dimensions are stored in `Cr3Directory`; Exif, Canon makernotes, GPS, and XMP
remain in their corresponding metadata directories.

The CR3 reader is a set of box readers registered by path (`ftyp`,
`moov/uuid:85c0b687-.../CMT1`, `uuid:eaf42b5e-.../PRVW`, ...), published as
`Cr3MetadataReader.ALL_READERS`; callers can pass them together with readers of
their own to `Cr3MetadataReader.readMetadata(InputStream, Iterable)`, or compile
them once with `Cr3MetadataReader.compile` and read each file with
`IsoBoxReaders.read` from a file context made by `Cr3MetadataReader.newRoot`, which
can hold per-file state and an error handler of their own. `THUMBNAIL_READER`,
`PREVIEW_READER` and `XMP_READER` can be replaced; `thumbnailReader` and
`previewReader` make replacements that also hand the image data and its length to
a callback, in the same pass. The CR3 layout is the standard ISO layout
(`IsoStandardLayout`) plus the 8-byte preamble of the preview UUID. The walk
descends only into containers on the way to a registered path and skips everything
else unread. A box with several readers is read into memory once, up to 64 MiB by
default (`IsoBoxReaders.DEFAULT_MAX_BUFFERED_PAYLOAD`);
`IsoBoxReaders.withMaxBufferedPayload` gives a compiled walk another limit. The
limit also holds for a reader that takes a payload whole
(`IsoBoxContext.payloadBytes`), as the readers of the Canon UUID boxes do: a
larger box is reported and not read. A walk
reports at most 100 problems per file (`IsoBoxContext.MAX_ERRORS`); one notice
then says that the rest are dropped.

`IsoBoxIterator` handles standard, large-size, EOF-terminated, and UUID boxes. It
limits nesting to 64 containers and buffered, unbounded EOF-terminated payloads
to 16 MiB. It reads nothing of a payload unless asked: callers get a reader
limited to the payload (a payload of up to 16 KiB is read in one piece on the
first read), a byte array that grows as data arrives (so a declared size larger
than the input fails at end of input instead of being allocated), or an iterator
over the payload's boxes, and whatever is left unread is skipped. An input that
ends inside a box throws `TruncatedInputException`; reading past the end of a
payload that is fully present throws a plain `EOFException`. Payloads larger than
`Integer.MAX_VALUE` cannot be read into an array and are reported as errors. The
CR3 reader reads only the `THMB` and `PRVW` headers, records where each JPEG lies
when it fits inside its box, and skips the JPEG images unless a replaced reader
hands them to a callback.

## Directory relationships

The CMT payloads' root directories follow the Exif model: the CMT2 (Exif SubIFD)
and CMT4 (GPS) roots are children of the CMT1 (IFD0) root, and the CMT3 (Canon
makernote) root is a child of the CMT2 root.

Both implementations capture the actual roots produced by those payloads and
link them within the same Canon UUID box, so box order does not matter. A missing
or duplicated parent payload does not cause a lookup in another UUID box or an
arbitrary choice between candidate parents. Nested TIFF relationships are
retained.

- .NET reads these payloads through the QuickTime reader. CMT roots without an
  unambiguous Exif parent remain roots; there is no CR3 container directory.
  The public `QuickTimeTiffHandler<T>` type and constructor are unchanged.
- Java's `Cr3Directory` represents the whole file. It is the parent of the XMP
  directory and of CMT roots that have no unambiguous Exif parent. Readers given a
  file context without a `Cr3Directory` do not link CMT roots.

## Verified implementation differences

| Area | .NET | Java |
| --- | --- | --- |
| File-type brands | Kept in `QuickTimeFileTypeDirectory` | Included in `Cr3Directory` |
| CR3 tag identifiers | Compressor/dimension tags use identifiers 1-5 | Brands use 1-3; compressor/dimension tags use 4-8; location tags use 9-12 |
| Thumbnail/preview location | Not exposed | `Cr3Directory` has offset (from the start of the input) and length tags for both JPEGs |
| Compressor version | ASCII, terminated at the first NUL | Removes trailing NUL bytes and decodes using the default Java charset |

The reader architectures and directory/tag layouts are intentional API
differences, not evidence of missing metadata. The thumbnail/preview location and
compressor-string behaviors above are observed differences, not a claim
that both implementations have equivalent validation or resource limits.
Compare identical bytes and the applicable specification before changing them.

## References

- [Canon CR3 format research](https://github.com/lclevy/canon_cr3)
- [Java CR3 implementation and parser regression fixes](https://github.com/drewnoakes/metadata-extractor/pull/731)
