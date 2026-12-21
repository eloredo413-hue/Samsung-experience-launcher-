# JLayer decoder (modified)

These files are the MP3 decoder from JLayer 1.0.1 by JavaZOOM, released under the
GNU Library General Public License version 2 or later (see `COPYING.LIB`).

Changes for Stringfall, all in `jl/decoder/LayerIIIDecoder.java`:

- the class is public, and has a `SpectrumListener` hook;
- when a listener is set, each granule's dequantised spectrum for the first channel
  is handed to it, the second channel is skipped, and the inverse MDCT and synthesis
  filter are not run (Stringfall only needs the spectrum to find notes).

The unmodified source is available from the JLayer project (javazoom.net) and Maven
Central (`javazoom:jlayer:1.0.1`, sources jar).
