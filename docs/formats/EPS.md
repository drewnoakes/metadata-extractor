# Encapsulated PostScript

EPS can contain a TIFF preview and Photoshop, ICC and XMP metadata blocks.
Both readers inspect the binary EPS header for a TIFF preview. In PostScript
comments, they recognize `%BeginPhotoshop`, `%%BeginICCProfile`, and
`%begin_xml_packet` for Photoshop resources, ICC profiles, and XMP respectively.

## References

- [Adobe Encapsulated PostScript specification](https://www.adobe.com/content/dam/acom/en/devnet/actionscript/articles/5002.EPSF_Spec.pdf)
- [Photoshop resources](PHOTOSHOP.md)
- [Exif and TIFF](EXIF.md)
