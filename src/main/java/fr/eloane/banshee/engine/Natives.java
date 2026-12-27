package fr.eloane.banshee.engine;

/**
 * Special routines called by the enemy scripts (opcode 8), by number. They read their own operands from the
 * script and return CONTINUE / YIELD / KILL like an opcode. Routines 0..63 are in {@link NativesLow},
 * 64..126 in {@link NativesHigh}.
 */
final class Natives {

    final Enemies en;
    final NativesLow low;
    final NativesHigh high;

    Natives(Enemies en) {
        this.en = en;
        this.low = new NativesLow(en);
        this.high = new NativesHigh(en);
    }

    /** Runs routine {@code n}; {@code at} = position of the calling opcode (to run it again next tick). */
    int run(int n, int at) {
        return n < 64 ? low.run(n, at) : high.run(n, at);
    }

    /** Display-stage step with a logic effect (wavy-beam phase), at the end of the tick. */
    void displayStep() {
        high.displayStep();
    }

    /** Light-polygon objects (searchlights): true = remove. */
    boolean lightPolygon(Enemy e) {
        return high.lightPolygon(e);
    }
}
