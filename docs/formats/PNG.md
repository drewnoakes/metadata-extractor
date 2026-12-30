# PNG

PNG metadata is stored in ancillary chunks. The `iCCP`, `zTXt` and compressed
`iTXt` chunks hold zlib streams whose inflated length is not declared anywhere
in the file. Deflate can expand data by more than 1000:1, so a chunk's
compressed length does not bound the memory needed to inflate it.

## Decompression limit

Both implementations inflate at most 16 MiB in total from the `iCCP`, `zTXt`
and `iTXt` chunks of a single PNG. The budget is shared, so repeated compressed
chunks cannot each inflate up to the limit. A chunk that exceeds the remaining
budget produces an error instead of its text or profile data: in the PNG
directory for `zTXt` and `iTXt`, and in the ICC directory for `iCCP`. Once the
budget is exhausted, later compressed chunks fail without being inflated. Other
chunks, including uncompressed `tEXt`, are still read. The
[ICC profile limits](ICC.md) apply as well.

This is a library resource policy, not a limit from the PNG specification.
libpng's default `PNG_USER_CHUNK_MALLOC_MAX` bounds the decompressed size of a
single ancillary chunk to 8,000,000 bytes.

## Implementation mapping and parity status

- Java: `Source/com/drew/imaging/png/PngMetadataReader.java`.
- .NET: `MetadataExtractor/Formats/Png/PngMetadataReader.cs`.

The .NET limit is implemented in
[drewnoakes/metadata-extractor-dotnet#490](https://github.com/drewnoakes/metadata-extractor-dotnet/pull/490),
which is not yet merged; earlier .NET releases have no equivalent limit.

Java also charges ICC tag data copied out of an `iCCP` profile to the shared
budget, because overlapping tag ranges could otherwise copy more bytes than were
inflated. .NET does not charge copies separately: its ICC reader shares arrays
for identical ranges and limits total distinct copied tag bytes to the declared
profile size, all of which must be inflated within the budget. Both therefore
bound `iCCP` memory, but a profile near the limit may succeed in .NET and fail
in Java. No same-input runtime comparison was performed.

## References

- [PNG specification](https://www.w3.org/TR/png/)
- [libpng: defending against decompression bombs](https://libpng.sourceforge.io/decompression_bombs.html)
- [Issue #379: PNG decompression bombs](https://github.com/drewnoakes/metadata-extractor/issues/379)
