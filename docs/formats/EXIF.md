# Exif and TIFF

Exif uses TIFF image file directories (IFDs) to store camera metadata,
including GPS and interoperability information. Maker notes use
manufacturer-specific layouts; some use IFDs, while others, such as Kodak
and Reconyx, are decoded directly.

Both readers can extract metadata from a JPEG stored in Panasonic RAW's
`JpgFromRaw` tag.

## References

- [Exif specifications (CIPA)](https://www.cipa.jp/e/std/std-sec.html)
- [TIFF specification](https://www.itu.int/itudoc/itu-t/com16/tiff-fx/docs/tiff6.pdf)
