# Photoshop resources and PSD

Photoshop image resource blocks occur in the PSD image resources section, in
JPEG APP13 segments with the `Photoshop 3.0` preamble, and in TIFF image-resource
tags. Resource blocks can carry Exif, IPTC, ICC profiles, and XMP.

## Directory relationships

The PSD file header and image resources are separate sections. The
`PsdHeaderDirectory` and Photoshop resource directory remain parentless peers;
the header is not a proxy for the whole PSD file. Decoded Exif, IPTC, ICC and XMP
resource payloads retain their Photoshop parent, including nested Exif IFD
relationships.

In Photoshop TIFF processing, XMP, ICC and Photoshop image-resource tag payloads
belong to the IFD containing the tag. Attaching an embedded extraction changes
only its root directories, preserving relationships established by its own
reader. No directories, tags or errors are added merely to provide a parent.

Photoshop resources found directly in a JPEG segment remain roots; a JPEG image
header in a separate segment is not their containing resource directory.

## References

- [Adobe Photoshop file formats](https://www.adobe.com/devnet-apps/photoshop/fileformatashtml/)
- [Exif and TIFF](EXIF.md)
