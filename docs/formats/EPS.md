# Encapsulated PostScript

EPS can contain a TIFF preview and Photoshop, ICC and XMP metadata blocks.
Both readers inspect the binary EPS header for a TIFF preview. In PostScript
comments, they recognize `%BeginPhotoshop`, `%%BeginICCProfile`, and
`%begin_xml_packet` for Photoshop resources, ICC profiles, and XMP respectively.

## Directory relationships

The EPS directory owns root directories extracted from those contained payloads.
Existing TIFF IFD and Photoshop resource relationships are preserved rather than
flattening every returned directory directly onto the EPS directory.

Both readers apply these links to the directories created by the current
EPS extraction only. Directory order, tag values and parsing errors are unchanged.

## References

- [Adobe Encapsulated PostScript specification](https://www.adobe.com/content/dam/acom/en/devnet/actionscript/articles/5002.EPSF_Spec.pdf)
- [Photoshop resources](PHOTOSHOP.md)
- [Exif and TIFF](EXIF.md)
