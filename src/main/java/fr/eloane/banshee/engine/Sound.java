package fr.eloane.banshee.engine;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static fr.eloane.banshee.engine.Fixed.w;

/**
 * The sound effects requested by the game: the four channels of the sound chip as the game keeps them (who plays
 * what, at which priority, period and volume, with the slides asked for by the scripts), and when each sample
 * ends. Nothing here makes a noise: the audio output reads the channels after each {@link Game#step()}.
 *
 * <p>Samples come from two tables per level, read from the game files: the global table (selector above 0) and the
 * level's own table (selector 0 or below). A request takes the first channel, in the order 3, 2, 1, 0, that the
 * entry allows and that is free or plays something of lower priority.
 *
 * <p>The end of a sample is computed from the frames: a playing channel reads {@code 3546895 / 50} colour clocks
 * per frame, one byte per {@code period} clocks, so the game state never depends on the audio thread.
 */
public final class Sound {

    /** Colour clocks of the sound chip in one PAL frame (3 546 895 Hz / 50, rounded). */
    private static final int CLOCKS_PER_FRAME = 70938;
    /** Shortest period the chip plays. */
    public static final int MIN_PERIOD = 113;

    private static final String[][] GLOBAL = {{"disk2", "soundfx"}, {"disk4", "soundfx4"}};
    private static final String[][] LEVEL = {
        {"disk2", "level1c"}, {"disk3", "level2c"}, {"disk3", "level3c"}, {"disk4", "level4c"}, {"disk1", "bossc"}};

    /** A sample of a table: signed 8-bit data, length in bytes, extra plays (-1 forever), priority per channel. */
    record Entry(byte[] file, int offset, int length, int repeat, int mode, int[] priority, int decay) {
    }

    /** One channel as the game keeps it, and its playback. */
    public static final class Channel {
        final int index;
        int seq, mode, repeat, volume, priority, period, volTarget, volStep, perTarget, perStep, selector;
        Entry entry;
        boolean dma;
        int clocks, pos, blocksLeft;
        int starts, stops;

        Channel(int index) {
            this.index = index;
        }

        /** A sample is being read (it may be silent: volume 0). */
        public boolean playing() {
            return dma;
        }

        /** Number of samples started on this channel: a change means a new sample from its start. */
        public int starts() {
            return starts;
        }

        /** Number of times the channel was cut (stolen or stopped), not counting the natural end of a sample. */
        public int stops() {
            return stops;
        }

        /** The game file holding the sample (signed 8-bit). */
        public byte[] data() {
            return entry == null ? null : entry.file();
        }

        public int offset() {
            return entry == null ? 0 : entry.offset();
        }

        /** Length of one play of the sample, in bytes. */
        public int length() {
            return entry == null ? 0 : entry.length();
        }

        /** Plays still to come after the current one (-1 = loops forever). */
        public int blocksLeft() {
            return blocksLeft;
        }

        /** Bytes of the current play already read. */
        public int position() {
            return pos;
        }

        /** Period of the chip (3546895 / period Hz). */
        public int period() {
            return period & 0xffff;
        }

        /** Volume 0..64. */
        public int volume() {
            return Math.max(0, Math.min(64, (short) volume));
        }
    }

    private final Channel[] channels = new Channel[4];
    private final byte[] global, levelFile;
    private final int globalTable, levelTable;
    private final boolean off;
    private final int[] saved = new int[4];
    /**
     * The engine sound as the reference renders it: the engine update writes its volume into the channel's period,
     * which the reference plays (a very high pitch); the original plays the period of the pitch table. Only for the
     * comparison with the reference traces.
     */
    boolean referenceEngine;
    private boolean muted;
    private int mutes;
    private final StringBuilder requests = new StringBuilder();

    Sound(Path extracted, int level, boolean off) {
        this.off = off;
        for (int i = 0; i < 4; i++) channels[i] = new Channel(i);
        global = read(extracted, GLOBAL[level >= 4 ? 1 : 0]);
        globalTable = 0;
        levelFile = read(extracted, LEVEL[level - 1]);
        levelTable = be32(levelFile, 0);
    }

    private static byte[] read(Path extracted, String[] f) {
        try {
            return Files.readAllBytes(extracted.resolve("unpacked").resolve(f[0]).resolve(f[1]));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int be16(byte[] b, int p) {
        return (b[p] & 0xff) << 8 | b[p + 1] & 0xff;
    }

    private static int be32(byte[] b, int p) {
        return be16(b, p) << 16 | be16(b, p + 2);
    }

    /** Entry of a selector: above 0 the global table (0x10 = first entry), else the level table (0 = first). */
    Entry entry(int selector) {
        int sel = (short) selector;
        byte[] f = sel > 0 ? global : levelFile;
        int table = sel > 0 ? globalTable : levelTable;
        int at = sel > 0 ? table + sel - 16 : table - sel;
        if (at < 0 || at + 16 > f.length) return null;
        int offset = table + be32(f, at);
        int len = 2 * be16(f, at + 4);
        if (len <= 0 || offset < 0 || offset + len > f.length) return null;
        int[] prio = {f[at + 10] & 0xff, f[at + 11] & 0xff, f[at + 12] & 0xff, f[at + 13] & 0xff};
        return new Entry(f, offset, len, (short) be16(f, at + 6), (short) be16(f, at + 8), prio,
                (short) be16(f, at + 14));
    }

    public Channel channel(int i) {
        return channels[i];
    }

    /** Sound is off (attract-mode demos). */
    public boolean off() {
        return off;
    }

    /** The game is paused: the channels are frozen and silent. */
    public boolean muted() {
        return muted;
    }

    /** Number of times the sound was muted by a pause. */
    public int mutes() {
        return mutes;
    }

    // =============================================================================================
    // requests

    /**
     * Plays a sample: handle 0 = sound off (or no such sample), -1 = no channel could take it, else the channel
     * number + 1. The channel's sequence word ({@link #seq}) tells later whether it still plays this sound.
     */
    int play(int selector, int period, int volume) {
        selector = w(selector);
        period = w(period);
        volume = w(volume);
        requests.append(' ').append("0x").append(Integer.toHexString(selector & 0xffff)).append(':')
                .append(period).append(':').append(volume).append('>');
        if (off) {
            requests.append('o');
            return 0;
        }
        Entry e = entry(selector);
        if (e == null) {
            requests.append('n');
            return 0;
        }
        Channel c = null;
        int p = 0;
        boolean steal = false;
        for (int k = 3; k >= 0; k--) {
            p = e.priority()[k];
            if (p == 0) continue;
            int cur = channels[k].priority;
            if (cur == 0) {
                c = channels[k];
                break;
            }
            if ((byte) p > (byte) cur) {
                c = channels[k];
                steal = true;
                break;
            }
        }
        if (c == null) {
            requests.append('-');
            return -1;
        }
        requests.append(c.index);
        if (steal) cut(c);
        c.selector = selector;
        c.priority = w(p - e.decay());
        c.entry = e;
        c.period = period;
        c.perTarget = -1;
        c.volume = volume;
        c.volTarget = -1;
        c.repeat = e.repeat();
        c.mode = e.mode() == 0 ? -1 : e.mode();
        c.seq = w(c.seq + 1);
        c.dma = true;
        c.clocks = 0;
        c.pos = 0;
        c.blocksLeft = e.repeat();
        c.starts++;
        return c.index + 1;
    }

    /** Sequence word of the channel of a handle (the value an owner keeps), or {@code otherwise} without a channel. */
    int seq(int handle, int otherwise) {
        return handle > 0 ? channels[handle - 1].seq : otherwise;
    }

    /** The channel of the handle still plays the sound that got this sequence word. */
    boolean owns(int handle, int seq) {
        return handle > 0 && handle <= 4 && channels[handle - 1].seq == w(seq);
    }

    /** The channel of an owned handle (see {@link #owns}). */
    Channel owned(int handle) {
        return channels[handle - 1];
    }

    /** An owner stops its sound at once: lowest priority, silent; the sample keeps being read. */
    void hardStop(int handle) {
        Channel c = channels[handle - 1];
        c.priority = 1;
        c.volume = 0;
        c.volTarget = 0;
        c.volStep = 0;
    }

    /** Fade-out by 2 per tick, given when an object whose looping level sound still plays is removed. */
    void fadeOutOnRemoval(int handle, int seq) {
        if (handle <= 0 || handle > 4) return;
        Channel c = channels[handle - 1];
        if ((short) c.selector < 0 && c.seq == w(seq)) {
            c.volTarget = 0;
            c.volStep = 2;
        }
    }

    /**
     * Keeps a looping sound going with a new period and volume (the players' engines): 0 = done, -1 = it must be
     * started again (not ours any more, stopped, or volume 0).
     */
    int update(int handle, int seq, int period, int volume) {
        if (off) return 0;
        if (handle <= 0) return -1;
        Channel c = channels[handle - 1];
        if (c.seq != w(seq) || c.priority <= 1) return -1;
        period = w(period);
        volume = w(volume);
        if (volume >= 0) {
            c.volTarget = -1;
            c.volStep = 0;
            c.volume = volume;
            if (volume == 0) {
                c.priority = 1;
                stop(c);
                return -1;
            }
            c.period = referenceEngine ? volume : period;
            c.perTarget = -1;
        }
        return 0;
    }

    private void stop(Channel c) {
        if (c.dma) cut(c);
    }

    private void cut(Channel c) {
        c.dma = false;
        c.stops++;
    }

    /** Per-tick update of the four channels: period and volume slides, a silent channel is stopped. */
    void tick() {
        if (off) return;
        for (Channel c : channels) {
            if (c.priority <= 1) continue;
            int t = c.perTarget;
            if (t > 0 && t != c.period) c.period = w(c.period + (w(t - c.period) >= 0 ? c.perStep : -c.perStep));
            int vol = c.volume;
            if (vol == 0) {
                c.priority = 1;
                stop(c);
                continue;
            }
            if (vol < 0) {
                c.volume = 0;
                c.priority = 1;
                stop(c);
                continue;
            }
            t = c.volTarget;
            if (t < 0 || t == vol) continue;
            vol = w(w(t - vol) >= 0 ? vol + c.volStep : vol - c.volStep);
            c.volume = vol;
            if (vol != 0) continue;
            c.repeat = 0;
            c.mode = 0;
            c.volTarget = 0;
            c.priority = 1;
            stop(c);
        }
    }

    /** Pause: the four volumes are kept and set to 0. */
    void mute() {
        for (int i = 0; i < 4; i++) {
            saved[i] = channels[i].volume;
            channels[i].volume = 0;
        }
        muted = true;
        mutes++;
    }

    /** End of the pause: the volumes come back. */
    void unmute() {
        for (int i = 0; i < 4; i++) channels[i].volume = saved[i];
        muted = false;
    }

    void beginFrame() {
        requests.setLength(0);
    }

    /** End of a frame: the playing samples move on by one frame (not while paused); a finished one frees its channel. */
    void endFrame(boolean paused) {
        if (paused) return;
        for (Channel c : channels) {
            if (!c.dma) continue;
            int p = Math.max(MIN_PERIOD, c.period & 0xffff);
            c.clocks += CLOCKS_PER_FRAME;
            int n = c.clocks / p;
            c.clocks -= n * p;
            c.pos += n;
            int len = Math.max(2, c.entry.length());
            while (c.dma && c.pos >= len) {
                if (c.blocksLeft < 0) {
                    c.pos -= len;
                } else if (c.blocksLeft > 0) {
                    c.blocksLeft--;
                    c.pos -= len;
                } else {
                    c.dma = false;
                    c.repeat = -1;
                    c.priority = 0;
                }
            }
        }
    }

    /** The sound part of a trace line: requests of the frame, then the four channels (seq/priority/volume/period). */
    public String traceField() {
        StringBuilder s = new StringBuilder(" | S");
        s.append(requests).append(" #");
        for (Channel c : channels) {
            if (c.priority == 0) s.append(" .");
            else s.append(' ').append(c.seq & 0xffff).append('/').append(c.priority).append('/').append(c.volume)
                    .append('/').append(c.period);
        }
        return s.toString();
    }
}
