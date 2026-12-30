# QuickTime

QuickTime files contain a hierarchy of atoms. Atoms share a size/type header,
but their payloads depend on the atom type. An atom may be a leaf or a container.
Handler context matters: atoms with the same name may need different decoding
depending on their enclosing media or metadata handler.

## Implementation mapping

- Java: `Source/com/drew/imaging/quicktime/` traverses atoms using handlers in
  `Source/com/drew/metadata/mov/`, including the `media` and `metadata` packages.
  The handler-based implementation selects how nested atoms are interpreted.
- .NET: `MetadataExtractor/Formats/QuickTime/` uses callbacks for traversal and
  metadata extraction. This reader also handles MP4 metadata.

The Java handler architecture is not a requirement for the .NET implementation.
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

## References

- [QuickTime file format specification](https://developer.apple.com/library/archive/documentation/QuickTime/QTFF/)
- [Media data structures](https://developer.apple.com/library/archive/documentation/QuickTime/QTFF/QTFFChap3/qtff3.html)
- [Metadata atoms](https://developer.apple.com/library/archive/documentation/QuickTime/QTFF/Metadata/Metadata.html)

[ISO base media / MP4](MP4.md) describes the related box format and the different
Java/.NET package layouts.

[Canon CR3](CR3.md) describes the Canon-specific metadata also read by the .NET
QuickTime implementation.
