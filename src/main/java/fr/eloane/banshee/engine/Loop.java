package fr.eloane.banshee.engine;

/**
 * The loop manoeuvre of levels 1-3: one entry per tick (index = loopIndex / 8) giving the vertical screen step.
 * The climb is cut near the top of the screen, the dive near the bottom. The steps are read from the game
 * executable.
 */
final class Loop {

    /** Index (in loopIndex units) of the first entry after the climb / after the dive. */
    static final int CLIMB_END = 0xd8, DIVE_END = 0x250;
    static final int CLIMB_CUT = 0xd0, DIVE_CUT = 0x248;
    /** loopIndex of the last entry. */
    static final int LAST = 0x2b8;

    /**
     * Second part of the table, used by the automatic flight of level 3: entries from {@link #FLIGHT_START}
     * (indices 4 modulo 8), {@link #FLIGHT_HOLD} = the entry before the steep climb the flight is held on.
     */
    static final int FLIGHT_START = 0x2c4, FLIGHT_HOLD = 0x32c;

    private final int[] dy, flightDy;
    /** Step read for the end marker of the first part (its step field overlaps the next entry's frame). */
    private final int markerDy;
    /** Index of the last entry of the second part. */
    private final int flightLast;

    Loop(Tables tables) {
        dy = tables.table("loop.steps");
        flightDy = tables.table("loop.flight.steps");
        markerDy = tables.table("loop.marker.step")[0];
        flightLast = FLIGHT_START + 8 * (flightDy.length - 1);
    }

    int dy(int loopIndex) {
        return dy[loopIndex >> 3];
    }

    /** Vertical step of any entry reached by the flight code (first part, its end marker, second part). */
    int flightDy(int loopIndex) {
        if (loopIndex <= LAST) return dy(loopIndex);
        if (loopIndex < FLIGHT_START) return markerDy;
        return flightDy[(loopIndex - FLIGHT_START) >> 3];
    }

    /** The entry is the last of its part. */
    boolean flightEnds(int loopIndex) {
        return loopIndex == LAST || loopIndex == flightLast;
    }
}
