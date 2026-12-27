# Banshee file formats

Formats of the game files read by the extractors (`fr.eloane.banshee.extract`). All values are big-endian.
Offsets are relative to the start of the file or of the block named.

## Disks and executable

- Four AmigaDOS disks, found and read by amiga-port-kit (`config_adf.json`). The extractor copies every
  file to `extracted/files/diskN/`.
- Many files are packed with Rob Northen ProPack (`RNC\x01` or `RNC\x02`; the original disks use method 2). They are decompressed to
  `extracted/unpacked/diskN/`.
- **RNC stream** (method 1): `"RNC" method:u8 unpackedSize:u32 packedSize:u32 crcU:u16 crcP:u16 leeway:u8
  chunks:u8`, then an LSB-first bit stream of little-endian 16-bit words with raw literal bytes in
  between. Each chunk starts with three Huffman tables (literal lengths, match distances, match
  lengths) and a 16-bit sub-chunk count.
- **Game executable**: a hunk executable packed with the RNC executable packer. Hunk 0 is the
  unpacker. Each packed CODE/DATA hunk holds `allocBytes:u32 allocLongsAndFlags:u32` followed by an
  RNC stream. The unpacked parts are written to `extracted/bans_exe/bans_h0..h3.bin`. The data
  block holds the menu font, the cut-scene palettes, the player shot shapes and the game texts.

## Level files

Each level has two files: `levelNf` (map, tiles, palettes, scripts) and `levelNc` (sprites).
The boss level uses `bossf` and `bossc`.

### `levelNf` header

| offset | content |
|---|---|
| +0x00 | word: level number |
| +0x02 | long: palette (192 colours, R,G,B as words, low byte used) |
| +0x06 | long: tile table |
| +0x0a | long: map stream |
| +0x0e | enemy type definitions |
| +0x12 | script base (all script offsets are relative to it) |
| +0x16 | 64-colour sepia palette |
| +0x1c | spawn list, walked against the scroll position |
| +0x24 / +0x28 | cloud layer map / tiles (levels 1 and 3 only) |
| +0x3c | attract-mode demo recording |
| +0x44 | HUD block |

- **Tiles**: 16x16 pixels, 7 bitplanes. In a tile table entry, bits `30-31 - 2*plane` give the
  plane code: 0 = 16 words stored, 1 = all ones, 2 = all zeros, 3 = one word repeated on 16 rows.
  The low 18 bits give the word offset of the plane data from the table start.
- **Map**: 24 tiles per row, 384 pixels including the hidden borders. The stream is decoded one
  tile index at a time.
- **Scripts**: 45 opcodes; the opcode word is the opcode index × 4. Opcode 8 calls a special
  routine, selected by a sub-op. The decoded scripts are exported as
  `assets/levels/<level>/<level>_enemies.json`.
- **Demo recording**: records of 4 words (count, P1 input, P2 input, buttons). A record lasts
  `count + 1` frames; a negative count ends the recording. Input bits: 0x0100 up, 0x0001 down,
  0x0200 left, 0x0002 right. Button bits: 0x8000 P1 fire, 0x4000 P2 fire, 0x0080 P1 second button,
  0x0040 P2 second button. In `bossf` the pointer equals the HUD block: the boss level has no demo.
- **Cloud layer**: map = word width (24), word height (300), long block size, then height × width
  tile words; data row 0 shows first. Tiles take 64 bytes each: per row, a word for plane A, then a
  word for plane B. While the layer is shown, the hardware colour is `(bg & 63) | A<<6 | B<<7`.
- **HUD block**:

  | offset | content |
  |---|---|
  | +0x000 | font, 192 × 8, 4 planes row-interleaved, stride 0x60 |
  | +0x3c0 | middle plate with the boss gauge, 64 × 42, 4 planes |
  | +0x900 | middle plate "players 1 / 2", same format |
  | +0xe40 | boss gauge fill patterns, 80 × 16, 4 planes |
  | +0x300 | colours 128..143 for the game (3 words each) |
  | +0x360 | colours 128..143, sepia variant |

### `levelNc`

- **Sprite bank**: a table of 20-byte entries: offset (long), width in words, height, hotspot x/y,
  bounding box (4 words). The image has 7 row-interleaved planes: a mask and 6 colour planes.
- **Side panel**: at header long [1]. It is a pair of attached AGA hardware sprites, 64 × 256.
  Each sprite has a 16-byte control block, then 256 lines of 8 bytes for plane A and 8 bytes for
  plane B, then a 16-byte end. The colour is `A | B<<1` for the even sprite and `A<<2 | B<<3` for
  the odd sprite; 0 is transparent.
- **Header longs [3] / [4]**: each is preceded by a word giving size/2 - 1. Depending on the level
  it holds:
  - a boss made of hardware sprites: a 16-byte header, then 4 or 6 sprites 64 pixels wide;
  - ripple masks: 8-byte entries, 48-pixel 1-plane frames;
  - a light sheet: 320 × 320, 1 plane.

## Screens and pictures

- `banspic1/2`, `introscreen`: 256 AGA colours (2 words per colour: high nibbles, then low
  nibbles), then at +1024 a 640 × 256 bitmap with 8 planes, row-interleaved.
- `picture.exe`: a HAM8 picture, 640 × 512. The 64 base colours are RGB bytes at 0x514; the bitmap
  starts at 1504 + 64.
- `core`: a 640 × 256 logo with 4 planes.
- Cut-scenes `introseq.00x`, `endseq1/2.00x`: 320 × 256, 4 interleaved planes. Their 16-colour
  palettes (3 words per colour) are stored in the executable.
- **Menu font**, in the executable's data block:
  - +0x0000: glyph table, 16-byte entries ending with a negative word: char, bitmap offset, mask
    offset, wide flag (0 = 16 px, otherwise 32), advance;
  - +0x05e6: colours 1..7;
  - +0x0602: RNC-packed bitmap, 640 × 81, 3 planes, stride 240.

## Sound and music

- **Sound effects**: sample tables of 16-byte entries (offset long, length in words, …), ending
  with a null entry. Samples are signed 8-bit. The rate each sample is played at is listed in
  `src/main/resources/fr/eloane/banshee/extract/sound_rates.txt`.
- **Music**: "The Player 6.0A" modules, converted to ProTracker M.K. The converter follows libxmp's
  prowizard `theplayer.c` (MIT licence).
  - Header: word sample-data offset, byte pattern count, byte sample count.
  - Sample headers, 6 bytes each.
  - Patterns: 4 words each, the offsets of their tracks.
  - Order list, ending with 0xff.
  - Tracks: 3-byte events. `c1 & 0x80` means the event is followed by a repeat/skip byte;
    `c1 == 0x80` copies `c2 + 1` earlier lines found `(c3 << 8) + c4` bytes back.
