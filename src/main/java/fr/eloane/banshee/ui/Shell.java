package fr.eloane.banshee.ui;

import fr.eloane.banshee.audio.Audio;
import fr.eloane.kit.display.Button;
import fr.eloane.kit.display.Frame;
import fr.eloane.kit.display.Game;
import fr.eloane.kit.display.Pad;
import fr.eloane.kit.display.image.Painter;
import fr.eloane.kit.display.image.Picture;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The game as the studio's kit runs it (amiga-port-kit), on desktop and Android: the current
 * screen 50 times a second, drawn into a 640×256 picture shown with each line twice (the Amiga's
 * hires pixels are twice as tall as wide).
 *
 * <p>The screens read key events: the desktop window posts the keyboard's ({@link #key}), and the
 * buttons of the kit's pad (gamepads, touch pad) become the keys they stand for.
 */
public final class Shell implements Screen.Host, Game {

    public static final int WIDTH = 640;
    public static final int HEIGHT = 256;
    /** Each line is shown twice: the Amiga's hires pixels are twice as tall as wide. */
    public static final int PIXEL_ASPECT_Y = 2;
    public static final int FPS = 50;

    /** Pad buttons and the keys they stand for. */
    private static final Button[] PAD = {
        Button.UP, Button.DOWN, Button.LEFT, Button.RIGHT, Button.FIRE, Button.FIRE2,
        Button.START, Button.SELECT,
    };
    private static final int[] PAD_KEYS = {
        KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_SPACE,
        KeyEvent.VK_ENTER, KeyEvent.VK_ESCAPE, KeyEvent.VK_P,
    };

    private final Picture framebuffer = new Picture(WIDTH, HEIGHT, true);
    private final int[] rgb = new int[WIDTH * HEIGHT * PIXEL_ASPECT_Y];
    private final Frame frame = new Frame(rgb, WIDTH, HEIGHT * PIXEL_ASPECT_Y);
    private final Queue<KeyEvent> keys = new ConcurrentLinkedQueue<>();

    private volatile Runnable onQuit = () -> { };
    private Screen screen;
    private volatile Screen pending;
    private boolean closed;

    /** The screen shown first. */
    public Shell(Screen first) {
        pending = first;
    }

    /** For the screens built with their host: the first one is given by {@link #setScreen}. */
    public Shell() {
    }

    /** What to do when the game quits (title screen): close the window, finish the activity. */
    public void onQuit(Runnable r) {
        onQuit = r;
    }

    /** A key of the keyboard, delivered to the screen before its next update (any thread). */
    public void key(KeyEvent e) {
        keys.add(e);
    }

    @Override
    public void setScreen(Screen next) {
        pending = next;
    }

    @Override
    public void quit() {
        onQuit.run();
    }

    @Override
    public void step(Pad pad) {
        for (int i = 0; i < PAD.length; i++) {
            if (pad.pressed(PAD[i]) || pad.released(PAD[i])) {
                keys.add(new KeyEvent(pad.pressed(PAD[i]) ? KeyEvent.KEY_PRESSED : KeyEvent.KEY_RELEASED,
                        PAD_KEYS[i], KeyEvent.CHAR_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD));
            }
        }
        Screen p = pending;
        if (p != null) {
            pending = null;
            screen = p;
            p.onShow();
        }
        Screen s = screen;
        for (KeyEvent e; (e = keys.poll()) != null; ) {
            if (s == null) {
                continue;
            }
            if (e.getID() == KeyEvent.KEY_PRESSED) {
                s.keyPressed(e);
            } else {
                s.keyReleased(e);
            }
        }
        if (s != null && pending == null) {
            s.update();
        }
        Audio.step();
        render();
    }

    @Override
    public void pace(double stepsPerSecond) {
        Audio.pace(stepsPerSecond);
    }

    @Override
    public Frame frame() {
        return frame;
    }

    /** The window is minimised or the application in the background: the game waits, the sound stops. */
    @Override
    public void paused(boolean on) {
        Audio.pause(on);
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        Screen s = screen;
        if (s != null) {
            s.dispose();
        }
        Screen p = pending;
        if (p != null && p != s) {
            p.dispose();
        }
    }

    private void render() {
        Screen s = screen;
        Painter g = framebuffer.createGraphics();
        try {
            if (s != null) {
                s.render(g);
            }
        } finally {
            g.dispose();
        }
        int[] src = framebuffer.pixels();
        for (int y = 0; y < HEIGHT; y++) {
            for (int r = 0; r < PIXEL_ASPECT_Y; r++) {
                System.arraycopy(src, y * WIDTH, rgb, (y * PIXEL_ASPECT_Y + r) * WIDTH, WIDTH);
            }
        }
    }
}
