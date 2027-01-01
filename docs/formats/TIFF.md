# TIFF and BigTIFF

TIFF stores tags in image file directories (IFDs). Tags may point to SubIFDs, and
each IFD can link to a follower IFD. DNG and many camera RAW formats use TIFF;
JPEG Exif segments also contain TIFF-formatted metadata.

## ASCII fields

TIFF ASCII fields may contain multiple NUL-terminated strings (TIFF 6.0,
pages 15–16), and the field's count includes the terminators. Both
implementations retain every counted byte, including terminators and any
later strings. Text and numeric conversions decode the value and use only the
characters before the first NUL character.

## Java parsing behavior

`StringValue.getBytes()` and `Directory.getByteArray()` expose all counted
bytes. `StringValue.toString()` and `Directory.getString()` stop at the first
decoded NUL character, including when a charset is supplied. This applies to
every `StringValue`, not only TIFF values. `Directory` numeric accessors also
parse only the text before the first NUL for plain `String` values. When integer
or long parsing fails, the numeric fallback packs the bytes before the first
zero byte. References into the GeoTIFF `GeoAsciiParams` pool are limited to
the bytes before its first NUL.

## References

- [TIFF 6.0 specification](https://www.itu.int/itudoc/itu-t/com16/tiff-fx/docs/tiff6.pdf)
- [BigTIFF design](https://libtiff.gitlab.io/libtiff/specification/bigtiff.html)
