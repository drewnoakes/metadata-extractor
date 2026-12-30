# WAV audio

WAV is a RIFF container. Metadata comes from the `fmt ` and `data` chunks and
from the text chunks of a `LIST` with the `INFO` list type. See
[RIFF](https://en.wikipedia.org/wiki/Resource_Interchange_File_Format) for the
chunk framing shared with AVI and WebP.

## INFO text chunks

The `INFO` chunks that carry artist, title, product, track number, date created,
genre, comments, copyright and software hold a `ZSTR`: a single-byte, NUL
terminated string. Writers commonly include the terminator in the declared chunk
size and round that size up to an even number of bytes, so a payload can end in
one or two NULs, and a payload can be empty.

The Java reader trims trailing NULs from the payload bytes and then decodes with
Windows-1252 as a fixed decoding assumption. The reader does not honor `CSET`
code-page declarations, so values written in other encodings may decode incorrectly.
Decoding with a fixed
single-byte encoding makes decoding independent of the JVM's default charset.
Bytes defined in Windows-1252 decode to their corresponding characters; undefined
bytes (0x81, 0x8D, 0x8F, 0x90 and 0x9D) decode to replacement characters.

## Implementation mapping and parity status

- Java: `Source/com/drew/metadata/wav/WavRiffHandler.java`, driven by
  `Source/com/drew/imaging/riff/RiffReader.java`.
- .NET: `MetadataExtractor/Formats/Wav/WavRiffHandler.cs` reads `fmt ` and
  `fact`, and its `ShouldAcceptList` returns false, so it does not read
  `LIST`/`INFO` chunks at all.

Reading `INFO` text chunks is a Java-only capability. The duration computed from
the `data` chunk, and the `fact` chunk that only .NET reads, were not compared
for this change; do not infer parity for them.

## References

- [WAVE file format](http://www-mmsp.ece.mcgill.ca/Documents/AudioFormats/WAVE/WAVE.html)
- [RIFF format reference, including the INFO list](http://www.neurophys.wisc.edu/auditory/riff-format.txt)
- [RIFF tag names](https://exiftool.org/TagNames/RIFF.html)
