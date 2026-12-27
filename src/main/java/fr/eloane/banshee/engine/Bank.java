package fr.eloane.banshee.engine;

/**
 * Banking automaton of the ships: 13 states. Each gives the horizontal step for the 4 speed levels and the next
 * state when the stick is pushed left, centred or pushed right. The state values are 22 apart (0..264), as in the
 * player record; 132 is the level flight.
 */
final class Bank {

    static final int CENTRE = 0x84;

    /** dx for speed 0, 2, 4, 6+; next state LEFT, NONE, RIGHT (read from the game executable). */
    private final int[][] t;

    Bank(Tables tables) {
        t = tables.rows("bank.steps", 7);
    }

    /** Next state; {@code dir} = -1 left, 0 none, +1 right. */
    int next(int state, int dir) {
        return t[state / 0x16][5 + dir];
    }

    /** Horizontal step of a state at a speed level (0, 2, 4, 6, 8). */
    int dx(int state, int speed) {
        return t[state / 0x16][Math.min(speed, 6) / 2];
    }
}
