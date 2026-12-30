# ICC profiles

ICC profiles describe colour characteristics and contain a header and tag table.
Profile sizes, tag counts, offsets, and lengths are untrusted input. A valid
range in the underlying file is not necessarily a valid range in the declared
profile. Compressed profiles also require bounds before or during decompression.

## Shared parsing limits

Both implementations accept declared profile sizes from 132 bytes through 16 MiB
and at most 4096 tag entries, including entries with empty or tiny payloads.
Tag-table and payload ranges are checked against the declared profile size.
Tags referencing identical data ranges share a byte array. Total distinct copied
tag payload bytes cannot exceed the declared profile size, bounding copies from
overlapping ranges. Profiles exceeding these limits produce errors in the ICC
directory; other metadata can still be read. The 16 MiB profile limit also
applies to compressed PNG profiles.

In JPEG, a profile can span several APP2 segments that each start with a 14-byte
`ICC_PROFILE` header. Both implementations join the segment payloads in a single
copy. An `ICC_PROFILE` segment shorter than its header, or joined payloads
exceeding 16 MiB, produce an ICC directory error and the profile is not read.

These are library resource policies, not maximum sizes prescribed by the ICC
specification. A profile's limits do not establish a whole-file memory bound.

## Tag descriptor range checks

Descriptors decode tag payloads lazily, when a description is requested, so a
payload that satisfied the tag-table checks can still declare string ranges
outside itself. In Java the `text`, `desc` and `mluc` branches check the range
against the payload before decoding and raise a buffer bounds error, which the
surrounding handler turns into a null description. A `text` payload shorter
than nine bytes, a `desc` string length below one, and an `mluc` record whose
offset and length leave the payload are all rejected this way.

.NET `IccDescriptor.GetTagDataString` has no equivalent check in those three
branches, so the same payloads raise `ArgumentOutOfRangeException` past its
`catch (IOException)`. That is a confirmed gap, not an intentional difference.
For an out-of-range `desc` length .NET returns null where Java raises the
bounds error internally; both produce a null description.

## Implementation mapping and parity status

- Java: `Source/com/drew/metadata/icc/IccReader.java`,
  `Source/com/drew/metadata/icc/IccDescriptor.java`.
- .NET: `MetadataExtractor/Formats/Icc/IccReader.cs`,
  `MetadataExtractor/Formats/Icc/IccDescriptor.cs`.

The former source-confirmed resource-policy gap was addressed by the merged Java
[parser-hardening work](https://github.com/drewnoakes/metadata-extractor/pull/758).
The shared limits were reviewed against Java `55c8e2cc` and .NET `658dc035`.
Do not treat that historical gap as outstanding or duplicate the landed fix.

No new same-input runtime comparison was performed for this documentation change;
do not infer parity for PNG decompression, dates, or descriptors. JPEG segment
assembly was aligned by comparing Java `readJpegSegments` with .NET
`ReadJpegSegments`.

## References

- [ICC specifications](https://www.color.org/icc_specs2.xalter)
- [ICC profile tag reference](https://exiftool.org/TagNames/ICC_Profile.html)
