# Exif and TIFF

Exif uses TIFF image file directories (IFDs) to store camera metadata,
including GPS and interoperability information. Maker notes use
manufacturer-specific layouts; some use IFDs, while others, such as Kodak
and Reconyx, are decoded directly.

Both readers can extract metadata from a JPEG stored in Panasonic RAW's
`JpgFromRaw` tag.

## Directory relationships

Exif IFD, GPS, interoperability and IFD-format maker-note directories retain
the parent supplied by the TIFF handler's directory stack. Directly decoded
Kodak and Reconyx maker notes also identify the containing Exif IFD as their
parent, without entering a new TIFF stack frame.

IPTC, ICC, Photoshop, XMP, PrintIM and other decoded metadata stored in an IFD
tag retain that IFD as their parent. Metadata nested inside Photoshop resources
keeps its existing relationships.

For Panasonic RAW's embedded JPEG tag, only the embedded extraction's root
directories acquire the RAW IFD as their parent. Existing Exif and Photoshop
descendants are not flattened onto the RAW IFD. Ordinary top-level JPEG metadata
segments remain peers; no parent is inferred from another segment's type.

Both implementations use synthetic TIFF and JPEG regression tests to verify
directory identity and nesting, not just directory names.

## Unicode comments in Java

For an eight-byte UNICODE header, Java starts decoding the text at byte
offset eight. A UTF-16 byte order mark determines the byte order when
present. Some writers store big-endian text even in little-endian TIFFs.
Without a mark, Java treats two leading printable ASCII characters in
big-endian order as a hint and otherwise defaults to little-endian.
Unmarked text can be ambiguous. The raw tag bytes remain available.

## References

- [Exif specifications (CIPA)](https://www.cipa.jp/e/std/std-sec.html)
- [TIFF specification](https://www.itu.int/itudoc/itu-t/com16/tiff-fx/docs/tiff6.pdf)
