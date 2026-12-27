package fr.eloane.banshee.audio;

import fr.eloane.banshee.engine.Sound;
import fr.eloane.kit.audio.Paula;

/**
 * Plays the game's sound effects: the four channels of {@link Sound} on a kit {@link Paula} of their own, mixed
 * with the music. Channels 0 and 3 are heard on the left, 1 and 2 on the right, each side with a quarter of the
 * other (crossfeed 0.25); the rate is 3546895 / period, the volume 0..64.
 *
 * <p>Call {@link #sync} once after every game step: a sample started by the step starts here, the period and
 * volume of each channel follow the game, a channel the game cut or freed is stopped. While the game is paused the
 * channels are stopped and, on leaving the pause, picked up where they were.
 */
public final class SoundOutput implements AutoCloseable {

    private final Paula paula;
    private final int[] starts = new int[4], stops = new int[4];
    private boolean frozen;

    public SoundOutput() {
        paula = new Paula(Audio.mixer().rate()).crossfeed(0.25f);
        Audio.mixer().add(paula);
    }

    /** Copies the state of the game's channels to the chip, after a step. */
    public void sync(Sound s) {
        if (s.muted()) {
            if (!frozen) {
                for (int i = 0; i < 4; i++) paula.channel(i).stop();
                frozen = true;
            }
            remember(s);
            return;
        }
        for (int i = 0; i < 4; i++) {
            Sound.Channel c = s.channel(i);
            Paula.Channel out = paula.channel(i);
            boolean restart = c.starts() != starts[i];
            if (restart || (frozen && c.playing())) {
                start(out, c, restart ? 0 : c.position());
            } else if (!c.playing() || c.stops() != stops[i]) {
                if (out.playing()) out.stop();
            }
            if (c.playing()) {
                out.period(Math.max(Sound.MIN_PERIOD, c.period()));
                out.volume(c.volume());
            }
        }
        frozen = false;
        remember(s);
    }

    private void remember(Sound s) {
        for (int i = 0; i < 4; i++) {
            starts[i] = s.channel(i).starts();
            stops[i] = s.channel(i).stops();
        }
    }

    /** Starts the channel's sample at byte {@code from} of its current play, with the plays still to come. */
    private static void start(Paula.Channel out, Sound.Channel c, int from) {
        byte[] d = c.data();
        if (d == null || !c.playing()) {
            out.stop();
            return;
        }
        int len = c.length();
        int at = Math.min(from, Math.max(0, len - 2));
        out.play(d, c.offset() + at, len - at, Math.max(Sound.MIN_PERIOD, c.period()), c.volume());
        if (c.blocksLeft() != 0) out.loop(d, c.offset(), len, c.blocksLeft());
    }

    @Override
    public void close() {
        paula.stopAll();
        Audio.mixer().remove(paula);
    }
}
