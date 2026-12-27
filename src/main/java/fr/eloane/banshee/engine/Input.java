package fr.eloane.banshee.engine;

/** Joystick bits of one player, as given to {@link Game#setInput}. */
public final class Input {

    public static final int UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8, FIRE = 16, FIRE2 = 32;

    private Input() {
    }
}
