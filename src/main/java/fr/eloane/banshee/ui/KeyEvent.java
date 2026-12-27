package fr.eloane.banshee.ui;

/**
 * A key pressed or released, as the screens read it: the codes and places of the original AWT
 * keys ({@code VK_*}, same values), built by the desktop window from GLFW keys and by the Android
 * activity from the kit's pad and the phone's keyboard.
 */
public final class KeyEvent {

    public static final int KEY_PRESSED = 401;
    public static final int KEY_RELEASED = 402;

    public static final int KEY_LOCATION_STANDARD = 1;
    public static final int KEY_LOCATION_LEFT = 2;
    public static final int KEY_LOCATION_RIGHT = 3;
    public static final int KEY_LOCATION_NUMPAD = 4;

    public static final char CHAR_UNDEFINED = 0xffff;

    public static final int VK_BACK_SPACE = 8;
    public static final int VK_ENTER = 10;
    public static final int VK_SHIFT = 16;
    public static final int VK_CONTROL = 17;
    public static final int VK_ALT = 18;
    public static final int VK_ESCAPE = 27;
    public static final int VK_SPACE = 32;
    public static final int VK_LEFT = 37;
    public static final int VK_UP = 38;
    public static final int VK_RIGHT = 39;
    public static final int VK_DOWN = 40;
    public static final int VK_0 = 48;
    public static final int VK_9 = 57;
    public static final int VK_A = 65;
    public static final int VK_D = 68;
    public static final int VK_F = 70;
    public static final int VK_G = 71;
    public static final int VK_N = 78;
    public static final int VK_P = 80;
    public static final int VK_S = 83;
    public static final int VK_W = 87;
    public static final int VK_Z = 90;
    public static final int VK_NUMPAD0 = 96;
    public static final int VK_NUMPAD2 = 98;
    public static final int VK_NUMPAD8 = 104;
    public static final int VK_NUMPAD9 = 105;
    public static final int VK_F1 = 112;
    public static final int VK_F2 = 113;
    public static final int VK_F3 = 114;
    public static final int VK_F4 = 115;
    public static final int VK_F5 = 116;
    public static final int VK_F7 = 118;
    public static final int VK_F8 = 119;
    public static final int VK_F9 = 120;
    public static final int VK_DELETE = 127;
    public static final int VK_KP_UP = 224;
    public static final int VK_KP_DOWN = 225;
    public static final int VK_ALT_GRAPH = 65406;

    private final int id;
    private final int keyCode;
    private final char keyChar;
    private final int keyLocation;

    public KeyEvent(int id, int keyCode, char keyChar, int keyLocation) {
        this.id = id;
        this.keyCode = keyCode;
        this.keyChar = keyChar;
        this.keyLocation = keyLocation;
    }

    /** {@link #KEY_PRESSED} or {@link #KEY_RELEASED}. */
    public int getID() {
        return id;
    }

    public int getKeyCode() {
        return keyCode;
    }

    /** The character typed (name entry), or {@link #CHAR_UNDEFINED}. */
    public char getKeyChar() {
        return keyChar;
    }

    public int getKeyLocation() {
        return keyLocation;
    }

    /** Kept from AWT: nothing else listens to the keys. */
    public void consume() {
    }
}
