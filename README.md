# Banshee, in Java

*[Version française](README_fr.md)*

The Amiga game **Banshee** (Core Design, 1994, AGA) in Java, for **PC and Android**, running **from the original game
disks**. The repository contains no game data. This is an unofficial, non-profit fan port.

The engine is native Java, with no emulation. It was rewritten from the behaviour of the original program and compared
step by step with a reference (see [Faithfulness](#faithfulness)). The game can be played from the introduction to the
ending, by one or two players, with its music and sounds; some small differences with the original remain. The picture
is shown by the [amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit) window (LWJGL), which also reads the
keyboard, gamepads and the touch pad.

## Screenshots

| | | |
|:---:|:---:|:---:|
| ![Menu](screenshots/01_title_menu.png) | ![Introduction](screenshots/02_intro.png) | ![Options](screenshots/08_options.png) |
| Main menu | Introduction | Options of the game |
| ![Level 1](screenshots/03_level1_powerups.png) | ![Haze in level 1](screenshots/04_level1_haze.png) | ![Level 2 boss](screenshots/05_level2_boss.png) |
| Level 1 | Haze in level 1 | Level 2 boss |
| ![Level 3](screenshots/06_level3.png) | ![Final boss](screenshots/07_final_boss.png) | ![Ending](screenshots/09_ending.png) |
| Level 3 | Final boss | Ending |

On Android, with the touch pad:

![Level 1 on Android](screenshots/10_android.png)

*These pictures are taken from this port running. The Banshee name, title, graphics and all original assets remain the
property of their respective authors and rights holders.*

## Playing

Download the latest version from the [Releases](../../releases/latest) page:

- **PC (Windows)**: `Banshee-<version>-windows.zip`, unzip it and run **`Banshee\Banshee.exe`**. Java is included,
  there is nothing to install.
- **Android** (14 or newer): `Banshee-<version>-android.apk`, open it on the phone and allow installation from that
  source.

## The game data

The port needs the four disks of the **original release** of the game, which you must own, as the **IPF** images of the
original, unmodified disks (the preservation format of the Software Preservation Society). They are identified by their
official SPS catalogue number:

| Disk | SPS number | IPF file | Release |
|---|---|---|---|
| Disk 1 (volume `bans1`, the program) | SPS 0633 | `Banshee_Disk1.ipf` | 1994, Core Design, AGA |
| Disk 2 (volume `bans2`) | SPS 0633 | `Banshee_Disk2.ipf` | 1994, Core Design, AGA |
| Disk 3 (volume `bans3`) | SPS 0633 | `Banshee_Disk3.ipf` | 1994, Core Design, AGA |
| Disk 4 (volume `bans4`) | SPS 0633 | `Banshee_Disk4.ipf` | 1994, Core Design, AGA |

The images can be given alone or in a `.zip`: the disks are recognised by the SPS release and disk numbers written in
them (see `config_adf.json`), whatever their names. Other copies (`.adf`, modified or cracked versions) are not
accepted.

The Eloane Studio logo is shown at each start; on first launch, the program looks for the disks meanwhile. If they are missing, it offers to
**import** them from your computer or phone (**Import files…**, or drop them on the window), or you can copy them into
the data folder (`~/.amiga-ports/banshee/adf` on PC, `Android/data/fr.eloane.port.banshee/files/adf` on Android). The
port never downloads the game.

No official re-release of the game was found: second-hand original disks are the way to get it.

Graphics, levels, texts, music and sounds are then converted once from the disks, in about a minute, and checked. They
are kept on your machine: `%APPDATA%\Banshee` on Windows, `~/Library/Application Support/Banshee` on macOS,
`~/.local/share/banshee` on Linux, the application's own storage on Android. The disks are never written to.

## Build and run

```
./gradlew run                    play; disks in ../adf, ~/.amiga-ports/banshee/adf or -Padf=<folder>
./gradlew test                   tests (those that read the disks are skipped when the disks are missing)
./gradlew checkDisks             find the disks, or have them imported, and describe them
./gradlew extractAssets          convert the game data again, from -Pdisks=<folder> if given
./gradlew releaseZip             the Windows version, with its own Java, in build/distributions
./gradlew releaseInstaller -Ptype=msi  an installer (Windows: WiX 3 in the PATH)
./gradlew -p android assembleRelease   the Android version (Android SDK; signed when android/keystore.properties exists)
```

| Option of `run` | Effect |
|---|---|
| `-Pbanshee.level=1..5` | start at the given level (5 = final boss) |
| `-Pbanshee.players=2` | start with both players |
| `-Pbanshee.cheat=true` | infinite lives (the original cheat) |

Java 21 (JDK); the Gradle wrapper is provided. The start-up screen, disk reading, unpacking, import, window,
renderings, gamepads, touch pad and sound come from [amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit),
which is built with the game and must sit two folders up, as in the studio's working folder:

```bash
git clone https://github.com/guillaumemonet/amiga-port-kit.git ports/amiga-port-kit
git clone https://github.com/guillaumemonet/banshee-java.git ports/banshee-java/banshee-java
cd ports/banshee-java/banshee-java
./gradlew run          # Windows: gradlew.bat run
```

Run this way, the game keeps its data beside the repository, never in it: `../adf` (your disks), `../extracted`
(unpacked files) and `../assets` (converted data).

## Manual

### Controls

| Action | Player 1 | Player 2 |
|---|---|---|
| fly | arrows | W A S D |
| fire; confirm in the menus (player 1) | space | F |
| loop the loop (second button) | Enter or Alt | G |

| Key | Effect |
|---|---|
| P | pause; P or fire resumes |
| Escape | leave the game and go back to the title |
| F1 to F4, in the menus | English, German, French, Danish |
| F11 or Alt+Enter | full screen |
| F12 | next rendering: sharp pixels, smooth, scanlines, CRT screen |

Player 2's keys follow their place on the keyboard: Z Q S D, F and G on an AZERTY keyboard. The second player joins
during the game by firing, as long as credits remain. As in the original, most of the other letters also pause.

Gamepads work as they are plugged in, for player 1: stick or D-pad to fly, A to fire, B to loop, Select to pause,
Start to leave the game.

On Android the game is played in landscape on a touch pad around the picture (D-pad or stick on the left, FIRE and
LOOP on the right, PAUSE at the top right, ESC at the top left), a keyboard or a gamepad. OPTIONS opens the options
during the game, which waits: rendering, the pad's theme, size, opacity and vibration. The back button closes the
options; otherwise it asks before leaving.

### Options of the game

The **Options** page of the main menu is the original's: controls of each player, players kept on screen, difficulty
(Easy, Normal, Hard) and split power-ups. As in the original, Easy has neither the ending nor the
high-score entry. The options last until the game is closed.

### Cheats

These are the original's own, typed in the menus:

| Code | Effect |
|---|---|
| `FLEV17` then Enter | infinite lives; during the game, N or F1 to F5 then finish the level |
| `I AM EXQUISITELY EVIL` then Enter | a surprise in the high scores |

### High scores

A score that beats the eighth of the table is entered with the player's name, on the keyboard or with the stick. The
table is kept from one session to the next in the saves folder of amiga-port-kit:
`~/.amiga-ports/banshee/saves/highscores.txt` on PC (or the folder given by the `port.saves.dir` system property), the
application's own storage on Android. On PC, deleting this file brings back the original table.

### Display

The **Options** screen of the launcher (click "Options" or press O while the logo is shown) chooses window or full
screen, the screen and its resolution, the window size, the rendering, the scaling, square pixels or a 4:3 picture, and
the pace. During the game, F11 and F12 change the display. The choices are kept in `~/.amiga-ports/banshee/display.properties`.

The picture runs at 50 Hz, as on a PAL Amiga, and the logic at 25 steps a second, one every two pictures, as in the
original. The window follows the pace of the screen when it can, for a smooth scrolling.

## How the code is organised

| Package | Contents |
|---|---|
| `fr.eloane.banshee.boot` | start-up: disks, first build of the data |
| `fr.eloane.banshee.extract` | conversion of the data: pictures, levels, enemies, panel, fonts, sounds, music |
| `fr.eloane.banshee.engine` | the game: levels, players, enemies and their scripts, shots, pick-ups, sound requests |
| `fr.eloane.banshee.render` | the picture: scenery, sprites, bosses, palette effects, side panel |
| `fr.eloane.banshee.audio` | music and sounds, on the sound chip of amiga-port-kit |
| `fr.eloane.banshee.ui` | introduction, title, menus, game screen, ending, name entry, PC window |

The same sources in `src/main/java` make the PC and Android versions; `android/` leaves out the four classes proper to
a computer (`Main`, `Boot`, `GameWindow`, `SetupWindow`) and adds its own activity.

What the ports share comes from amiga-port-kit: disk images and their identification (`kit-adf`, `kit-data`), RNC
unpacking and executable reading (`kit-amiga`), window, touch pad and pictures (`kit-display`), Paula, ProTracker and
The Player 6.0 music (`kit-audio`), start-up screens (`kit-launcher`). The sound of each step of the game is sent right
after it, so that it stays in step with the picture.

## Faithfulness

The engine is compared with a reference that runs the behaviour of the original program. This reference and its
recordings are development tools kept outside this repository. At the last check:

- 18 games are identical, over 584,377 pictures' worth of play: the four demos shipped with the game, ten scripted
  games (the five levels, with one and two players) and four more for Easy, Hard, leaving the game and going from one
  level to the next. Players, enemies, shots, scores and random numbers are compared at every picture;
- in the 14 scripted games, the sounds asked for are the same, at the same moment;
- 19,293 pictures taken from the demos and the ten scripted games are the same, pixel for pixel.

`PipelineTest` checks the conversion each time the tests run, when the disks are present: each of the 3,276 files made
from them must match its expected hash.

The comparison is made with the reference, not with an Amiga: where the reference is known to be wrong, see below.

## Known differences

- the large sprite shown at the start of a level is missing;
- the mouse can be chosen in the options, but does not work;
- when the screen shakes, the picture moves by whole pixels; the original moves it by half pixels;
- the high scores are kept when the game is closed;
- colour cycling, lightning, the speed of the panel's counters and the pitch of the engine sound follow the original,
  and not the reference, which was wrong. They are therefore not covered by the comparison;
- the loading times of the disks are left out, and the length of the pages shown meanwhile is approximate;
- the name-entry tune starts at the beginning of the piece;
- still to be checked by eye and ear on the original: the engine sound, the game-over sequence and the length of the
  mission pages.

## Origin of the sources

No original source code was ever released. The port was written from the behaviour of the original program, read from
the player's disks and studied through analysis (disassembly included); not one byte of that program is included in
this repository. The few tables of numbers the program had compiled in are read from the player's own disks.

## Legal Notice & Game Assets

### Independent Engine Implementation

This project is an independent reimplementation of the *Banshee* engine, designed to reproduce the original game's
behaviour on modern platforms.

The engine was written from the original program (see [Origin of the sources](#origin-of-the-sources)) and compared
with it step by step, through a reference. No original code is reused: the repository contains none of the original
game's code or executables, and no emulator.

### Rights holders

The holders of the rights were researched in December 2026, from public sources (encyclopaedias, the press, company
announcements) and trademark searches (INPI, TMview); this is not legal advice:

- *Banshee* was developed and published in 1994 by **Core Design** (Derby, United Kingdom).
- Core Design came under the control of **Eidos** in 1996. In 2006 its staff and assets were sold to Rebellion;
  according to these sources, the intellectual property stayed with Eidos.
- Eidos was bought by **Square Enix** in 2009. In 2022 **Embracer Group** bought its western studios, with more than 50
  games of the back catalogue. The list of these games is not public.
- The likely holder is therefore Embracer Group, or else Square Enix; we have found nothing that settles it. No trade
  mark related to the game was found, which does not make the game free of rights.

If you hold the rights, or know who does, please open an issue or contact the author: we will gladly ask for your
permission, credit you as you wish, or take the project down at your request. Until then, any request for removal will
be honoured without argument.

### Original Game Files

This project requires original game files to run.

**Original game files are not included in this project.**

Users must obtain and provide their own game files from a legally authorized source. Before downloading or using this
engine, users are required to confirm that they possess a legally obtained copy of the original game.

The port is developed and tested only on preservation images of the original, unmodified release (IPF images of the
Software Preservation Society, with their official SPS numbers). It does not rely on, and does not support, cracked or
otherwise modified versions of the game.

Neither the repository, the PC package nor the APK contains the game data, and the port never downloads it. The data
converted from the disks stays on the user's machine.

Eloane Studio does not host, distribute, or provide unauthorized copies of copyrighted game assets.

### Screenshots

The screenshots in this README are taken from this port running, only to illustrate the project. The game's name,
title, graphics and all original assets shown remain the property of their respective authors and rights holders.

### Copyright & Trademarks

All original game names, trademarks, graphics, music, levels and other proprietary assets of *Banshee* (© 1994 Core
Design) remain the property of their respective copyright holders.

This project is an independent, unofficial implementation and is not affiliated with, endorsed by, or sponsored by the
original game's developers or publishers.

This project is strictly non-commercial; if a rights holder wishes it to be taken down, just open an issue or contact
the author.

### License

The code of this repository is under the [MIT license](LICENSE). It covers neither the game data, which this repository
does not contain, nor the Eloane Studio name and logo: see
[branding/LICENSE.md](https://github.com/guillaumemonet/amiga-port-kit/blob/main/branding/LICENSE.md) in
amiga-port-kit. The libraries delivered with the game are listed in [THIRD-PARTY.md](THIRD-PARTY.md), and the work some
classes of amiga-port-kit are adapted from in its own
[THIRD-PARTY.md](https://github.com/guillaumemonet/amiga-port-kit/blob/main/THIRD-PARTY.md).

### Preservation

The purpose of this project is to preserve the technical behavior and gameplay experience of classic video games while
making them accessible on modern systems.

The engine is provided for compatibility, preservation, and educational purposes.

## Credits

Original game: **Core Design** (1994); programming Søren Hannibal, graphics Jacob "Jade" Andersen, music and sound
Martin Iveson. Java version: **[Guillaume Monet](https://github.com/guillaumemonet)**,
[Eloane Studio](https://studio.eloane.fr/en/). Start-up screen, disk reading, display and sound:
[amiga-port-kit](https://github.com/guillaumemonet/amiga-port-kit).
