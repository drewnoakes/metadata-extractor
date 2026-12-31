# HEIF / HEIC / AVIF

HEIF uses the ISO base media file format. Read [ISO base media / MP4](MP4.md)
as well when changing shared box parsing.

## References

The Java package documentation previously linked this background resource:

- [HEIF thesis (historical repository URL)](https://dspace.cc.tut.fi/dpub/bitstream/handle/123456789/24147/heikkila.pdf?sequence=1)
- [HEIF format overview](https://nokiatech.github.io/heif/)

The historical link is retained for provenance; its availability and contents
have not been revalidated. It is not a substitute for the relevant specification.

## Implementation mapping and parity status

- Java: `Source/com/drew/metadata/heif/`.
- .NET: `MetadataExtractor/Formats/Heif/` and
  `MetadataExtractor/Formats/Iso14496/`.

The Java picture handler reads Exif items, XMP from MIME items of type
`application/rdf+xml`, and embedded ICC profiles in `rICC` and `prof`
colour-information boxes.

Java joins the extents of an item in memory before handing it to its reader. An
item whose extents add up to more than 64 MiB, or that has an extent with a
negative or overflowing offset or length, is reported as an error and not read.

Java-only behavior: item data (`Exif`, `mime` items) is located by `meta/iloc`
and read from `mdat` on the way through the file. When `mdat` precedes `meta`,
a `File` or `RandomAccessReader` input (`HeifMetadataReader.readMetadata(IsoInput)`,
`readMetadata(File)`, or `ImageMetadataReader.readMetadata(File)`) reads the
item data by position after the walk; an `InputStream` input keeps the top-level
boxes before `meta` in memory until `meta` is read, up to
`IsoBoxReaders.DEFAULT_MAX_BUFFERED_PAYLOAD` (64 MiB) in all, and reports the
items as not read beyond that. Item data is handed over in input order in each
of these cases. With `meta` before `mdat`, the usual order, nothing is buffered
either way.

`HeifMetadataReader.readMetadata(SequentialReader)` uses the same single-pass
box walk and buffering as the `InputStream` overload. It does not mark or reset
the supplied reader.

This is not a complete feature inventory. Do not
infer equivalent item, property, Exif, XMP, thumbnail, or transformation support
from the shared format name. Compare the same sample bytes and the applicable
specification before recording a capability gap or claiming parity.

## Directory relationships

Java's file-type and picture-handler directories remain peers. Handler selection
does not establish containment, and the picture handler aggregates properties
and metadata from multiple items. Its Exif, XMP and ICC extraction roots remain
unparented rather than implying unverified image-item ownership. Existing nested
TIFF relationships are retained.

The .NET implementation has different property-directory representations,
including existing property-to-ICC links. No new item-association or containment
relationships are inferred in either implementation.
