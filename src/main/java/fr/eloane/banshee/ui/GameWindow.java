package fr.eloane.banshee.ui;

import fr.eloane.banshee.audio.Audio;
import fr.eloane.kit.audio.desktop.DesktopAudio;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.desktop.KitWindow;

import static org.lwjgl.glfw.GLFW.*;

/**
 * The desktop window: the studio's shared window (amiga-port-kit, {@link KitWindow}, LWJGL/OpenGL)
 * runs the game ({@link Shell}) at 50 Hz, in step with the monitor, and shows what it draws.
 * Renderings and picture shape on F12, full screen on F11 or Alt+Enter, gamepads; sound through
 * OpenAL.
 *
 * <p>The screens read key events: GLFW keys are translated here. Movement and fire keys follow the
 * key's place on the keyboard (WASD on a QWERTY is ZQSD on an AZERTY), the other letters the
 * letter printed on it.
 */
public final class GameWindow {

    /** Letters used for movement and fire (player 2): by place, not by letter. */
    private static final String PLACED_LETTERS = "WASDFG";

    private final KitWindow window;
    private final Shell shell = new Shell();

    public GameWindow(String title) {
        window = KitWindow.open(title, "banshee", new Geometry(Shell.WIDTH, Shell.HEIGHT * Shell.PIXEL_ASPECT_Y, 2));
        // the keyboard reaches the screens as key events; the gamepads through the kit's pad
        for (int k : new int[] {GLFW_KEY_LEFT, GLFW_KEY_RIGHT, GLFW_KEY_UP, GLFW_KEY_DOWN,
            GLFW_KEY_LEFT_CONTROL, GLFW_KEY_RIGHT_CONTROL}) {
            window.unbind(k);
        }
        window.onKey((key, scancode, pressed, mods) -> {
            int[] vk = translate(key, scancode);
            if (vk != null) {
                char c = character(key, scancode, vk[0]);
                shell.key(new KeyEvent(pressed ? KeyEvent.KEY_PRESSED : KeyEvent.KEY_RELEASED, vk[0], c, vk[1]));
            }
        });
        shell.onQuit(window::close);
    }

    /** The game: the host of the screens. */
    public Shell shell() {
        return shell;
    }

    /** Shows the first screen and runs until the game quits or the window is closed. */
    public void start(Screen first) {
        shell.setScreen(first);
        Audio.start(DesktopAudio::open);
        try {
            window.run(shell);
        } finally {
            shell.close();
            Audio.close();
        }
    }

    /** A GLFW key as an AWT key code and key location; null for a key the game does not use. */
    static int[] translate(int key, int scancode) {
        int std = KeyEvent.KEY_LOCATION_STANDARD;
        int left = KeyEvent.KEY_LOCATION_LEFT;
        int right = KeyEvent.KEY_LOCATION_RIGHT;
        if (key >= GLFW_KEY_A && key <= GLFW_KEY_Z) {
            char placed = (char) key;
            if (PLACED_LETTERS.indexOf(placed) >= 0) {
                return new int[] {placed, std};
            }
            char printed = KitWindow.letter(key, scancode);
            return new int[] {printed != 0 ? printed : placed, std};
        }
        if (key >= GLFW_KEY_0 && key <= GLFW_KEY_9) {
            return new int[] {KeyEvent.VK_0 + key - GLFW_KEY_0, std};
        }
        if (key >= GLFW_KEY_KP_0 && key <= GLFW_KEY_KP_9) {
            return new int[] {KeyEvent.VK_NUMPAD0 + key - GLFW_KEY_KP_0, KeyEvent.KEY_LOCATION_NUMPAD};
        }
        if (key >= GLFW_KEY_F1 && key <= GLFW_KEY_F9) {
            return new int[] {KeyEvent.VK_F1 + key - GLFW_KEY_F1, std};
        }
        return switch (key) {
            case GLFW_KEY_UP -> new int[] {KeyEvent.VK_UP, std};
            case GLFW_KEY_DOWN -> new int[] {KeyEvent.VK_DOWN, std};
            case GLFW_KEY_LEFT -> new int[] {KeyEvent.VK_LEFT, std};
            case GLFW_KEY_RIGHT -> new int[] {KeyEvent.VK_RIGHT, std};
            case GLFW_KEY_SPACE -> new int[] {KeyEvent.VK_SPACE, std};
            case GLFW_KEY_ENTER -> new int[] {KeyEvent.VK_ENTER, std};
            case GLFW_KEY_KP_ENTER -> new int[] {KeyEvent.VK_ENTER, KeyEvent.KEY_LOCATION_NUMPAD};
            case GLFW_KEY_ESCAPE -> new int[] {KeyEvent.VK_ESCAPE, std};
            case GLFW_KEY_BACKSPACE -> new int[] {KeyEvent.VK_BACK_SPACE, std};
            case GLFW_KEY_DELETE -> new int[] {KeyEvent.VK_DELETE, std};
            case GLFW_KEY_LEFT_CONTROL -> new int[] {KeyEvent.VK_CONTROL, left};
            case GLFW_KEY_RIGHT_CONTROL -> new int[] {KeyEvent.VK_CONTROL, right};
            case GLFW_KEY_LEFT_SHIFT -> new int[] {KeyEvent.VK_SHIFT, left};
            case GLFW_KEY_RIGHT_SHIFT -> new int[] {KeyEvent.VK_SHIFT, right};
            case GLFW_KEY_LEFT_ALT -> new int[] {KeyEvent.VK_ALT, left};
            case GLFW_KEY_RIGHT_ALT -> new int[] {KeyEvent.VK_ALT, right};
            default -> null;
        };
    }

    /** The character a key types, for name entry: letters, digits and space. */
    private static char character(int key, int scancode, int vk) {
        if (key >= GLFW_KEY_A && key <= GLFW_KEY_Z) {
            char printed = KitWindow.letter(key, scancode);
            return printed != 0 ? printed : (char) key;
        }
        if (vk >= KeyEvent.VK_0 && vk <= KeyEvent.VK_9) {
            return (char) vk;
        }
        if (vk >= KeyEvent.VK_NUMPAD0 && vk <= KeyEvent.VK_NUMPAD9) {
            return (char) ('0' + vk - KeyEvent.VK_NUMPAD0);
        }
        return vk == KeyEvent.VK_SPACE ? ' ' : KeyEvent.CHAR_UNDEFINED;
    }
}
