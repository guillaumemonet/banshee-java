package fr.eloane.banshee.android;

import android.util.Log;
import android.view.KeyEvent;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import fr.eloane.banshee.audio.Audio;
import fr.eloane.banshee.boot.Disks;
import fr.eloane.banshee.extract.DataSetup;
import fr.eloane.banshee.ui.Shell;
import fr.eloane.banshee.ui.TitleScreen;
import fr.eloane.kit.audio.android.AndroidAudio;
import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.display.Button;
import fr.eloane.kit.display.Game;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.TouchKey;
import fr.eloane.kit.display.android.GameActivity;
import fr.eloane.kit.display.android.PadInput;
import fr.eloane.kit.launcher.android.PortDisks;

/**
 * Banshee on the studio's game activity (amiga-port-kit): picture, renderings, touch pad, gamepads,
 * full screen, pause, Back. The four disks were found before by the studio's launcher; the game data
 * is built from them into the application's storage on the first launch, as on desktop.
 *
 * <p>Touch pad: the stick on the left flies, FIRE shoots and confirms, LOOP loops the loop;
 * PAUSE at the top right, ESC at the top left leaves the game.
 */
public final class BansheeActivity extends GameActivity<Path> {

    private Path data() {
        return new File(getFilesDir(), "banshee").toPath();
    }

    /** Data already built (the disks are no longer needed), or the four disks. */
    @Override
    protected boolean ready(DiskSet disks) {
        return new DataSetup(data(), log(null)).isReady() || disks.size() >= Disks.COUNT;
    }

    /** Builds the game data from the four disks, once. */
    @Override
    protected Path prepare(DiskSet set, Progress progress) throws Exception {
        Path data = data();
        if (new DataSetup(data, log(null)).isReady()) {
            return data;
        }
        if (set.size() < Disks.COUNT) {
            throw new IOException("Banshee needs its " + Disks.COUNT + " disks");
        }
        new DataSetup(data, log(progress)).build(Disks.of(set));
        return data;
    }

    @Override
    protected Game game(Path data) throws Exception {
        Audio.rate(AndroidAudio.rate()); // before the first sound: the phone's own rate
        Shell shell = new Shell();
        shell.setScreen(new TitleScreen(shell, data.resolve("assets"), PortDisks.saves(this)));
        shell.onQuit(this::quit);
        Audio.start(AndroidAudio::open);
        return shell;
    }

    @Override
    protected Geometry geometry() {
        return new Geometry(Shell.WIDTH, Shell.HEIGHT * Shell.PIXEL_ASPECT_Y, 2);
    }

    @Override
    protected List<TouchKey> touchKeys() {
        return List.of(
                TouchKey.action(Button.FIRE, "FIRE"),
                TouchKey.action(Button.FIRE2, "LOOP"),
                TouchKey.top(Button.SELECT, "PAUSE", TouchKey.Place.TOP_RIGHT),
                TouchKey.top(Button.START, "ESC", TouchKey.Place.TOP_LEFT));
    }

    /** Physical keyboard: Space fires, Enter loops, Esc leaves, P pauses. */
    @Override
    protected void bindKeys(PadInput input) {
        input.bind(KeyEvent.KEYCODE_SPACE, Button.FIRE).bind(KeyEvent.KEYCODE_ENTER, Button.FIRE2)
                .bind(KeyEvent.KEYCODE_ESCAPE, Button.START).bind(KeyEvent.KEYCODE_P, Button.SELECT);
    }

    @Override
    protected void onDestroy() {
        boolean playing = currentGame() != null;
        super.onDestroy();          // closes the Shell
        if (playing) {
            Audio.close();
        }
    }

    /** The log of the data build: to logcat, and its steps ("== ...") to the kit's message. */
    private static PrintStream log(Progress progress) {
        return new PrintStream(new OutputStream() {
            private final StringBuilder line = new StringBuilder();

            @Override
            public void write(int b) {
                if (b != '\n') {
                    line.append((char) b);
                    return;
                }
                String s = line.toString().strip();
                line.setLength(0);
                Log.i("banshee", s);
                if (progress != null && s.startsWith("== ")) {
                    progress.step(s.substring(3));
                }
            }
        }, true, StandardCharsets.UTF_8);
    }
}
