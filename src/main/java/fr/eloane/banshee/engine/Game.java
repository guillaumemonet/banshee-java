package fr.eloane.banshee.engine;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static fr.eloane.banshee.engine.Fixed.w;

/**
 * One level in progress, played by one or two players, or an attract-mode demo.
 * {@link #step()} advances one display frame (50 Hz); the game logic runs on every other frame.
 *
 * <p>A game is a chain of levels: {@link #newGame} builds the first one, {@link #nextLevel} the next one from the
 * players carried over; {@link #start} is the "press fire" start loop (who joins). {@link #play} does both for
 * tests and quick starts.
 */
public final class Game {

    /** State after a step. */
    public enum State { RUNNING, GAME_OVER_FADE, LEVEL_COMPLETE, GAME_COMPLETE, GAME_OVER, QUIT }

    static final int UP = 0x100, DOWN = 0x001, LEFT = 0x200, RIGHT = 0x002;
    /** Horizontal scroll speed thresholds, speeds -10..10. */
    private final int[] SCROLL_TH;
    /** Score bands of the dynamic difficulty (BCD). */
    private final int[] SCORE_BANDS, TOTAL_BANDS;
    /** Explosion length of a ship in frames (pairs of the explosion table), levels 1-3 / 4-5. */
    private static final int EXPLOSION_13 = 24, EXPLOSION_45 = 15;

    final LevelData level;
    final Tables tables;
    private final Bank bank;
    private final Loop loop;
    final Sound sound;
    private final Path assets;
    private final GameOptions options;
    private final boolean demo;
    private final int[] input = new int[2];
    private final boolean keepOnScreen;
    final boolean splitPowerups;
    /** Menu difficulty: 0 normal, +1 easy, -1 hard. */
    final int difficultyOption;
    final boolean cheat;
    /** Players 1 / 2 in one-button mode (the second joystick button is not read). */
    private final boolean oneButtonP1;
    private State state = State.RUNNING;
    /**
     * High-score records of the whole game {score (6 decimal digits), player 0/2}: one per player who ran out of
     * lives, at most 8.
     */
    private final List<int[]> records;
    private boolean started;

    final Player[] players = {new Player(0), new Player(1)};
    final Enemies enemies;
    final Shots shots;
    final Pickups pickups;
    final LightLayer light = new LightLayer(this);
    final Display display = new Display(this);

    int gameMode;                       // bit 7: P1 in play, bit 6: P2 in play
    int credits = 4;
    int levelNumber, minGun, maxGun, minSpeed;
    int scrollY, scrollYTop, scrollX, scrollXSpeed, killWindowLow, killWindowHigh;
    int mapLoopOffset, mapLoopPoint, scrollReverse, scrollMode, ffSpeed, reverseSpeed;
    int narrowMode, xMin = 14, xMax = 370, screenYMin = 15, screenYMax = 236;
    int randomA, randomB, randomC;
    int fireBits, pressBits;            // fire held / new presses (bit 7 P1, bit 6 P2)
    int prevButtons = 0xc0;
    /** Last key byte written by the keyboard (Amiga form: complement of code * 2 + up), and the last one read. */
    private int keyByte, lastKey;
    /** Pause (a paused tick only reads the controls). */
    boolean paused;
    /** Game-over dim running (no keys, no joins) and its amount 0..0x100. */
    boolean dimActive;
    int dim;
    /** Game-over slow motion: counter of the tick length, idle frames left before the next tick. */
    private int slowCounter = 3, idleFrames;
    /** Frame without logic between two ticks. */
    private int loopWait;
    /** Level-end request (signed): set by the scripts, natives, cheat key, demo end; negative = the boss escaped. */
    int levelEndFlag;
    int quitRequest, continueCountdown;
    int difficulty, difficultyPhase, difficultyBias, scoreBand, totalBand, lifeTerm, timeCounter, scoreTotal;
    int flash, shake, bombActive, bombRequest;
    int bossBarState, bossEnergy, bossMax;
    int shieldMode, exitFlight, storm;
    int nextSpawnVX, nextSpawnVY;
    /** Secret mode typed in the main menu (never in this port: always 0). */
    int secretMode;
    /** Boss drawn with hardware-sprite rules (display only): the object it is attached to, or none. */
    Enemy spriteBossOwner;
    /** Display only: graphics block (3 or 4 of the level graphics file) of the sprite boss, 0 = none shown. */
    int spriteBossBlock;
    /** Display only: number of times an attach routine asked for the boss sprite parts to be redrawn. */
    int spriteBossResets;
    /**
     * Display only (final boss): display line (0x2c = screen row 0) from which the hardware sprites go behind the
     * playfield, -1 = no such line.
     */
    int spriteSplitLine = -1;
    static final int BORDER_SPRITES_OFF = 0, BORDER_SPRITES_BAND = 1, BORDER_SPRITES_SIDES = 2;
    /**
     * Sprites visible in the screen border (display only): OFF; BAND = from line 0x2c to 0x12c; SIDES = only in the
     * horizontal band 0x07..0x65 of lines 0x2c..0xc1, everywhere after.
     */
    int borderSprites;
    int spawnPointer;
    /** Spawn pointer saved by a level-3 script, restored when the reverse / fast-forward scroll ends. */
    int savedSpawnPointer;
    /**
     * Cursor into the shared block of globals from 0x404 (global number of the entry): arm list of the arm
     * boss (6-byte entries), slot bytes of the level-3 formation. Reset to 0x404 when the reverse scroll ends.
     */
    int listCursor;
    /** The wavy-beam boss (level 2), or none; the scripts clear it by writing 0 to globals 0x8f0 / 0x8f2. */
    Enemy beamObject;
    private final Map<Integer, Integer> scriptGlobals = new HashMap<>();
    private int demoPointer, demoTimer;
    private boolean ticked;
    /** Screen shake of the last tick, in half pixels (display only). */
    private int shakeShift;
    /** Lightning codes of the storm, previous and current, number of codes read (display only). */
    private int lightningPrev, lightningCode, lightningReads;

    private Game(Path assets, int levelNumber, boolean demo, GameOptions options, Game previous) {
        Path ex = extracted(assets);
        this.assets = assets;
        this.level = LevelData.load(ex, levelNumber);
        this.tables = new Tables(ex);
        this.bank = new Bank(tables);
        this.loop = new Loop(tables);
        SCROLL_TH = tables.table("scroll.thresholds");
        SCORE_BANDS = tables.table("score.bands");
        TOTAL_BANDS = tables.table("total.bands");
        this.demo = demo;
        GameOptions o = options == null ? new GameOptions() : options;
        this.options = o;
        this.records = previous != null ? previous.records : new ArrayList<>();
        this.oneButtonP1 = !demo && o.controlP1 == 2;
        this.sound = new Sound(ex, levelNumber, demo);
        this.keepOnScreen = o.keepPlayersOnScreen;
        this.splitPowerups = o.splitPowerups;
        // options: -1 easy, +1 hard; the game's own convention is the opposite
        this.difficultyOption = demo ? 0 : -Integer.signum(o.difficulty);
        this.cheat = !demo && o.infiniteLives;
        this.enemies = new Enemies(this, level);
        this.shots = new Shots(this, level);
        this.pickups = new Pickups(this);

        this.levelNumber = level.number;
        minGun = level.minGun;
        maxGun = level.maxGun;
        minSpeed = level.minSpeed + (difficultyOption != 0 ? 2 : 0);
        shieldMode = this.levelNumber >= 4 ? 0x12 : 0;
        spawnPointer = level.spawnList;
        demoPointer = level.demo;
        if (previous != null) carryOver(previous);
        for (Player p : this.players) {
            p.respawn(0);
            p.gun = Math.max(p.gun, minGun);
            if (minSpeed > p.speed) {
                p.speed = minSpeed;
                p.vSpeed = minSpeed / 2 + 4;
            }
        }
        scrollYTop = 0xff;
        scrollX = clampScrollTarget();
        display.ringInit();
        scrollStep();
        hScroll();
        if (demo) {
            gameMode = 0xc0;
            for (Player p : this.players) {
                p.lives = 2;
                p.loops = 3;
                p.score = 0;
            }
            started = true;
        }
    }

    /** Players saved at the end of the previous level: game mode, credits and the kept fields of each player. */
    private void carryOver(Game prev) {
        gameMode = prev.gameMode & 0xff;
        credits = prev.credits & 0xff;
        for (int i = 0; i < 2; i++) {
            Player from = prev.players[i], to = players[i];
            if ((gameMode & 1 << to.bit) == 0) continue;
            to.podA = from.podA & 0xff;
            to.podB = from.podB & 0xff;
            to.tokens = from.tokens & 0xff;
            to.special = (byte) from.special;
            to.spread = from.spread & 0xff;
            to.lives = from.lives & 0xff;
            to.specialLevel = from.specialLevel & 0xff;
            to.loops = from.loops & 0xff;
            to.gun = from.gun & 0xff;
            to.width = from.width & 0xff;
            to.speed = from.speed & 0xff;
            to.vSpeed = (to.speed >> 1) + 4;
            to.score = from.score;
        }
    }

    /**
     * The start loop: a player whose fire button is held ({@code fire}: bit 7 player 1, bit 6 player 2) and who is
     * not in play joins (it costs a credit). Called once, before the first {@link #step()}.
     */
    public void start(int fire) {
        if (started) return;
        started = true;
        for (Player p : players) {
            if ((fire & 1 << p.bit) == 0 || inPlay(p)) continue;
            p.x = p.pid == 0 ? 144 : 240;
            join(p);
            display.joinTimer = 0;
        }
    }

    /** Start-loop fire bits of 1 or 2 players. */
    public static int fireOf(int players) {
        return players >= 2 ? 0xc0 : 0x80;
    }

    /** The extracted game files beside the assets folder. */
    static Path extracted(Path assets) {
        return assets.toAbsolutePath().normalize().resolveSibling("extracted");
    }

    /** Attract-mode demo of a level (1..4): both players replay the recording of the level. */
    public static Game demo(Path assets, int level) {
        return new Game(assets, level, true, null, null);
    }

    /** A level started by 1 or 2 players (a new game, started at once). */
    public static Game play(Path assets, int level, int players, GameOptions options) {
        Game g = newGame(assets, level, options);
        g.start(fireOf(players));
        return g;
    }

    /** The first level of a new game (1..5), waiting for {@link #start}. */
    public static Game newGame(Path assets, int level, GameOptions options) {
        return new Game(assets, level, false, options, null);
    }

    /** The next level after a {@link State#LEVEL_COMPLETE}, with the players carried over, waiting for {@link #start}. */
    public Game nextLevel() {
        return new Game(assets, Math.min(5, levelNumber + 1), false, options, this);
    }

    private void join(Player p) {
        p.lives = 2;
        p.loops = 3;
        p.score = 0;
        display.joinTimer = w(display.joinTimer + 300);
        if (credits == 0) return;
        credits--;
        gameMode |= 1 << p.bit;
        p.respawn(scrollY);
        continueCountdown = 0;
    }

    boolean inPlay(Player p) {
        return (gameMode & 1 << p.bit) != 0;
    }

    /** Joystick bits ({@link Input}) of a player, held until changed. */
    public void setInput(int player, int bits) {
        input[player] = bits;
    }

    // =============================================================================================
    // frames

    /**
     * One frame; false once the level has ended (see {@link #state()}). During the game-over slow motion
     * ({@link State#GAME_OVER_FADE}) it keeps returning true until the dim is complete.
     */
    public boolean step() {
        ticked = false;
        sound.beginFrame();
        boolean running = frame();
        sound.endFrame(paused);
        return running;
    }

    private boolean frame() {
        if (state == State.GAME_OVER_FADE) return gameOverFrame();
        if (state != State.RUNNING) return false;
        if (!started) start(fireOf(1));
        if (loopWait > 0) {
            loopWait--;
            vblank();
            return true;
        }
        boolean wasPaused = paused;
        if (wasPaused) pausedTick();
        else tick();
        if (wasPaused && !paused) sound.unmute();
        else if (!wasPaused && paused) sound.mute();
        continueCheck();
        vblank();
        loopWait = 1;
        if (quitRequest < 0) {
            state = State.QUIT;
            return false;
        }
        if (quitRequest > 0) {
            state = State.GAME_OVER_FADE;
            return !afterGameOverTick();
        }
        if (gameMode != 0 && levelEndFlag != 0) {
            if (demo) ticked = false;               // the end of the recording: no new playfield
            state = levelNumber >= 5 ? State.GAME_COMPLETE : State.LEVEL_COMPLETE;
            return false;
        }
        return true;
    }

    /** End of a frame that ran a tick: bombs, flash, shake and storm, or the game-over dim. */
    private void vblank() {
        if (ticked && !dimActive) flashShakeBomb();
        if (dimActive) dimStep();
    }

    /** Dim of the game over: +2 per frame up to 0x100. */
    private void dimStep() {
        if (dim == 0x100) return;
        dim = w(dim + 2);
        if (quitRequest < 0) dim = w(dim + 2);
        if (dim >= 0x100) dim = 0x100;
    }

    /**
     * A frame of the game-over slow motion: a full tick followed by idle frames, one more each two ticks; the
     * enemies that can sink sink once per tick; the dim runs every frame.
     */
    private boolean gameOverFrame() {
        if (idleFrames > 0) {
            idleFrames--;
            vblank();
        } else {
            if (paused) pausedTick();
            else tick();
            int d0 = slowCounter & 0xffff;
            slowCounter = w(slowCounter + 1);
            idleFrames = Math.max(1, d0 >>> 1);
            vblank();
        }
        return !(idleFrames == 0 && afterGameOverTick());
    }

    /** Sinking enemies (flag bit 12), and the end of the slow motion once the dim is complete. */
    private boolean afterGameOverTick() {
        int d0 = ((dim & 0xffff) << 16 >>> 5) + 0x20000;
        for (Enemy e = enemies.head; e != null; e = e.next) {
            if ((e.flags & 0x1000) != 0) e.y += d0;
        }
        if (dim == 0x100) {
            state = State.GAME_OVER;
            return true;
        }
        return false;
    }

    /** A paused tick: only the controls are read (pause, quit, join). */
    private void pausedTick() {
        readInput();
    }

    /** One logic tick (25 Hz), in the order of the original. */
    private void tick() {
        ticked = true;
        display.beginTick();
        scrollTick();
        readInput();
        difficultyStep();
        narrowLimits();
        for (Player p : players) {
            p.safe = true;
            if (inPlay(p)) move(p);
            else p.x = 192;
        }
        hScroll();
        spawn();
        display.overlayStep();
        bossBarStep();
        bombRequests();
        shots.fire(players[0]);
        shots.fire(players[1]);
        shots.update();
        pickups.update();
        display.smokeAndSparks();
        enemies.update();
        lightDamage();
        sound.tick();
        for (Player p : players) p.contactEnabled = false;
        for (Player p : players) {
            if (inPlay(p)) draw(p);
        }
        display.cloudStep();
        light.prepare();
        light.draw(enemies.natives.high);
        display.stage();
        shots.freeConsumed();
        enemies.natives.displayStep();
        light.test();
    }

    /**
     * Boss gauge plate of the side panel: 1..8 = fading in (then 0x10, shown), 0x11..0x18 = fading out (then 0,
     * the players plate again). One step per tick, at the panel update.
     */
    private void bossBarStep() {
        int v = bossBarState;
        if (v == 0 || (v & 0xf) == 0) return;
        bossBarState = w(v + 1);
        if (v >= 0x10 ? v > 0x17 : v >= 8) bossBarState = v >= 0x10 ? 0 : 0x10;
    }

    /** Levels with a light layer: a ship lit at the end of the last tick loses 5 energy unless protected. */
    private void lightDamage() {
        if (shieldMode == 0) return;
        for (Player p : players) {
            if (!inPlay(p) || !p.lit) continue;
            p.lit = false;
            if (p.safe) continue;
            p.invulnTimer = 14;
            sound.play(p.sfxBase() + 0x20, 0x64, 0x28);
            p.energy = w(p.energy - 5);
            if (p.energy <= 0) {
                p.energy = 0;
                p.safe = true;
                p.death = 10;
            }
        }
    }

    private void continueCheck() {
        if (gameMode != 0) return;
        if (credits != 0) {
            continueCountdown = w(continueCountdown - 1);
            if (continueCountdown > 0) return;
            if (continueCountdown < 0) {
                continueCountdown = 125;
                return;
            }
        }
        quitRequest = 1;
        dimActive = true;
    }

    // =============================================================================================
    // scrolling

    /** Vertical scroll of a tick: normal, reverse (level 3), fast forward or stopped. Modes change on rows. */
    private void scrollTick() {
        if ((scrollY & 0xf) != 0) {
            if (scrollMode == 0) scrollStep();
            else if (scrollMode > 0) reverseScroll();
            else fastForward();
            return;
        }
        if (scrollReverse == 0) {
            if (scrollMode != 0) {                      // end of a special mode (the map decoder too)
                display.restoreStream();
                spawnPointer = savedSpawnPointer;
                reverseSpeed = 0;
                scrollMode = 0;
            }
            scrollStep();
        } else if (scrollReverse < 0) {
            fastForward();
        } else {
            if (scrollMode <= 0) {                      // start of a reverse scroll
                scrollMode = 1;
                display.ringReverseStart();
            }
            reverseScroll();
        }
    }

    /** Fast forward: speed grows to 0x80, (speed / 8) + 1 pixels per tick; scrollMode -1 = stopped. */
    private void fastForward() {
        if (scrollMode == -1) return;
        if (ffSpeed != 0x80) ffSpeed = w(ffSpeed + 1);
        for (int n = (ffSpeed & 0xffff) >>> 3; n >= 0; n--) scrollStep();
    }

    /** Reverse scroll: accelerates while the level position is past 0x375f, then slows down and ends. */
    private void reverseScroll() {
        if (w(scrollY - mapLoopOffset) > 0x375f) {
            if (reverseSpeed != 0x70) reverseSpeed = w(reverseSpeed + 4);
        } else {
            reverseSpeed = w(reverseSpeed - 2);
            if (reverseSpeed == 0x10) {
                exitFlight = 0;
                scrollReverse = 0;
                listCursor = 0x404;
            }
        }
        int d1 = w(reverseSpeed - 8);
        int n = d1 >> 3;
        if (n > 0 || d1 == 0 || d1 == 2 || d1 == 5 || d1 == 6) {
            do {
                reverseStep();
            } while (--n > 0);
        }
    }

    private void reverseStep() {
        scrollY = w(scrollY - 1);
        scrollYTop = w(scrollYTop - 1);
        for (Player p : players) p.y = w(p.y - 1);
        killWindowLow = w(scrollY - 0x28);
        killWindowHigh = w(killWindowLow + 0x150);
        display.ringReverse(scrollY);
    }

    private void scrollStep() {
        display.ringForward(scrollY, mapLoopPoint != 0 && mapLoopPoint == scrollY);
        if (mapLoopPoint != 0 && mapLoopPoint == scrollY) {
            int inc = levelNumber == 1 ? 0x80 : 0x100;
            mapLoopPoint = w(mapLoopPoint + inc);
            mapLoopOffset = w(mapLoopOffset + inc);
        }
        scrollY = w(scrollY + 1);
        scrollYTop = w(scrollYTop + 1);
        for (Player p : players) p.y = w(p.y + 1);
        killWindowLow = w(scrollY - 0x28);
        killWindowHigh = w(killWindowLow + 0x150);
    }

    private int clampScrollTarget() {
        if (narrowMode != 0) return 0x80;
        int t = w(players[0].x + players[1].x - 0x101);
        return t <= 0 ? 1 : Math.min(t, 0x100);
    }

    private void hScroll() {
        int diff = w(clampScrollTarget() - scrollX);
        int v = 0;
        if (diff != 0) {
            v = scrollXSpeed;
            int k = v + 10;
            if (diff > 0) {
                if (diff >= SCROLL_TH[k]) v++;
                else if (diff <= SCROLL_TH[k - 1]) v--;
            } else {
                if (diff <= SCROLL_TH[k]) v--;
                else if (diff >= SCROLL_TH[k + 1]) v++;
            }
        }
        scrollXSpeed = v;
        scrollX = w(scrollX + v);
    }

    private void spawn() {
        int p = spawnPointer;
        if (level.s16(p) < 0) return;
        while (true) {
            int trigger = level.s16(p);
            if (trigger < 0) break;
            int pos = w(scrollY - mapLoopOffset);
            if (pos > trigger) {
                p += 12;
                continue;
            }
            if (pos != trigger) break;
            enemies.create(level.s16(p + 2), w(level.s16(p + 4) - 2 + mapLoopOffset), level.u16(p + 6),
                    level.u16(p + 8), level.u16(p + 10));
            p += 12;
        }
        spawnPointer = p;
    }

    void stirRandom() {
        randomB = w(randomB + 0x19a3);
        int d = w(randomB + players[0].x + players[1].y);
        randomA = w(randomA + d);
        randomC = w(Fixed.subLowByte(randomC, d));
    }

    // =============================================================================================
    // input, difficulty

    /** Data-block offset of the key map: action bits of each key (indexed by 0x7f - key code). */
    private static final int KEY_MAP = Tables.offset("key.map");
    /** Key byte of the Esc key going down, of the P key going down. */
    private static final int ESC_DOWN = 0x75, P_DOWN = 0xcd;
    /** Action bits of a key: loop of player 1 / player 2, finish the level (cheat), quit, pause. */
    private static final int KEY_QUIT = 0x10, KEY_SKIP = 0x20, KEY_PAUSE = 0x04;

    /**
     * A key of the keyboard went down or up ({@code code}: the Amiga key code, e.g. 0x45 Esc, 0x19 P, 0x40 Space,
     * 0x50.. F1..). Only the last key event before a tick counts, as with the original keyboard handler.
     */
    public void key(int code, boolean down) {
        keyByte = ~((code << 1) | (down ? 0 : 1)) & 0xff;
    }

    private void readInput() {
        if (demo) {
            demoTimer = w(demoTimer - 1);
            if (demoTimer < 0) {
                int count = level.s16(demoPointer);
                if (count < 0) {
                    levelEndFlag = 1;
                    return;
                }
                demoTimer = count;
                players[0].input = level.u16(demoPointer + 2);
                players[1].input = level.u16(demoPointer + 4);
                int b = level.u16(demoPointer + 6);
                fireBits = b >> 8;
                pressBits = b & 0xff;
                demoPointer += 8;
            }
            int k = keyByte;
            if (k != lastKey) {
                lastKey = k;
                if (k == ESC_DOWN) {
                    quitRequest = -1;
                    return;
                }
            }
            if (((input[0] | input[1]) & Input.FIRE) != 0) quitRequest = -1;     // a real fire button
            return;
        }
        pressBits = 0;
        fireBits = 0;
        int buttons = 0;
        for (int i = 0; i < 2; i++) {
            Player p = players[i];
            int m = input[i];
            int d = ((m & Input.UP) != 0 ? UP : 0) | ((m & Input.DOWN) != 0 ? DOWN : 0)
                    | ((m & Input.LEFT) != 0 ? LEFT : 0) | ((m & Input.RIGHT) != 0 ? RIGHT : 0);
            if (p.knockTicks != 0) {
                d = (d & p.knockMask) | p.knockForce;
                p.knockTicks--;
            }
            p.input = d;
            if ((m & Input.FIRE) != 0) fireBits |= 1 << p.bit;
            if ((m & Input.FIRE2) != 0) buttons |= 1 << p.bit;
        }
        // one-button mode of player 1: the second buttons read as held (no new press), for player 2 too
        if (oneButtonP1) buttons = 0xc0;
        pressBits = buttons & ~prevButtons;
        prevButtons = buttons;
        int k = keyByte;
        if (k != lastKey) {
            lastKey = k;
            if ((k & 1) != 0) {                     // a key went down (bit 0 of the complement)
                int code = (~k & 0xff) >> 1;
                pressBits |= tables.byte0(KEY_MAP + 0x7f - code);
                keyActions();
                return;
            }
        }
        if ((pressBits & 0x3f) == 0) {
            if (dimActive) return;
            joinCheck();
            return;
        }
        keyActions();
    }

    /** Quit, level skip (cheat), pause keys; otherwise the join check. Nothing while the game-over dim runs. */
    private void keyActions() {
        if (dimActive) return;
        int k = pressBits;
        if ((k & KEY_QUIT) != 0) {
            paused = false;
            quitRequest = -1;
            return;
        }
        if (cheat && (k & KEY_SKIP) != 0) levelEndFlag = 1;
        if ((k & KEY_PAUSE) != 0 && continueCountdown == 0) {
            if (lastKey == P_DOWN) {                // P toggles
                if (fireBits != 0 || paused) {
                    paused = false;
                    return;
                }
            } else if (fireBits != 0) {
                paused = false;
                return;
            }
            if (gameMode != 0) paused = true;
            return;
        }
        joinCheck();
    }

    /** A player out of the game holding fire joins (player 1 first) while credits remain; any fire unpauses. */
    private void joinCheck() {
        if (exitFlight == 0 && credits != 0) {
            int d = ~gameMode & 0xc0 & fireBits;
            if (d != 0) {
                Player p = (d & 0x80) != 0 ? players[0] : players[1];
                p.x = p.pid == 0 ? 144 : 240;
                join(p);
                paused = false;
                return;
            }
        }
        if (fireBits != 0) paused = false;
    }

    private void difficultyStep() {
        difficultyPhase = (difficultyPhase + 4) & 0xc;
        Player p1 = players[0], p2 = players[1];
        switch (difficultyPhase) {
            case 0 -> scoreBand = w(band(p1.score, SCORE_BANDS) + band(p2.score, SCORE_BANDS)) >> 1;
            case 4 -> totalBand = band(scoreTotal, TOTAL_BANDS);
            case 8 -> {
                timeCounter = w(timeCounter + 1);
                int a = Math.min((timeCounter & 0xffff) >> 5, 0x20);
                lifeTerm = w(a + 2 * (p1.lives + p2.lives) + p1.loops + p2.loops);
            }
            default -> {
                int d = ((p1.podA + p2.podA + p1.podB + p2.podB) & 0xff) << 5;
                if (p1.special >= 0) d += 0x28;
                if (p2.special >= 0) d += 0x28;
                d += ((((lifeTerm & 0xffff) >>> 1) + scoreBand + totalBand) & 0xffff) >>> 1;
                d += (p1.width + p2.width) << 2;
                d += (p1.speed + p2.speed - 2 * minSpeed) << 1;
                d += p1.gun + p2.gun - 2 * minGun + p1.specialLevel + p2.specialLevel;
                d += (p1.tokens + p2.tokens) << 5;
                d += difficultyBias;
                d &= 0xffff;
                if (gameMode == 0xc0) d = (((d << 3) + d) & 0xffff) >>> 4;
                if (difficultyOption == 0) d += 0x40;
                else if (difficultyOption < 0) d += 0x80;
                if (w(d - 0x100) >= 0) d = 0xff;
                difficulty = w(d);
            }
        }
    }

    private static int band(int v, int[] t) {
        int k = 0;
        for (int s = 8; s >= 1; s >>= 1) {
            k += s;
            if (v - t[k] < 0) k -= s;
        }
        return k * 4;
    }

    private void narrowLimits() {
        if (narrowMode == 0) {
            xMin = 14;
            xMax = 370;
        } else if (narrowMode > 0) {
            if (xMin < 78) xMin += 2;
            if (xMax > 306) xMax -= 2;
            pressBits &= 0x3f;
            int forces = 0;
            for (Player p : players) {
                if (!inPlay(p)) continue;
                int f = p.x < 100 ? RIGHT : p.x >= 284 ? LEFT : 0;
                p.input = (p.input & 0x101) + f;
                forces |= f;
            }
            if (forces == 0) {
                narrowMode = -1;
                xMin = 78;
                xMax = 306;
            }
        }
    }

    // =============================================================================================
    // players

    private void move(Player p) {
        p.prevX = p.x;
        if (p.death >= 0) {
            if (shieldMode != 0) {
                if (p.death == 0x1c) bigBang(p);
            } else {
                if (p.death == 2) {
                    p.x = Math.max(xMin + 2, Math.min(p.x, xMax - 2));
                    sound.play(p.sfxBase() + 0x10, 0x12c, 0x1c);        // falling
                }
                if (p.death == 0x2c) bigBang(p);
            }
            p.death += 2;
            return;
        }
        if (exitFlight != 0) {
            // automatic flight: no control, the loop table runs (from its start if the ship was not looping)
            p.engineTarget = 0;
            p.loopIndex = p.loopIndex >= 0 ? p.loopIndex + 8 : 0;
            engineSound(p);
            return;
        }
        if (p.loopIndex < 0) {
            if ((pressBits & 1 << p.bit) != 0 && p.loops != 0) {
                p.invulnTimer = 0;
                p.loops--;
                p.loopIndex = 0;
            } else {
                if (p.invulnTimer == 0) p.safe = false;
                steer(p);
                return;
            }
        }
        p.loopIndex += 8;
        if (shieldMode != 0) {
            steer(p);
            return;
        }
        p.engineTarget = w(p.loopIndex - 0x1e0) > 0 ? 0x1a : 0;
        engineSound(p);
    }

    /** The explosion of a ship: its engine stops and will start again from silence. */
    private void bigBang(Player p) {
        sound.play(p.sfxBase(), 0x2bc, 0x40);
        p.engineVol = 0;
        p.enginePitch = 0x32;
    }

    /** Data-block offsets of the engine pitch tables (periods by pitch, levels 1-3 / 4-5). */
    private static final int ENGINE_PITCH_13 = Tables.offset("engine.pitch.13"),
            ENGINE_PITCH_45 = Tables.offset("engine.pitch.45");

    /** The engine of a ship: the pitch follows its target by 2, the volume rises to 0x20, the loop keeps playing. */
    private void engineSound(Player p) {
        if (p.enginePitch != p.engineTarget) p.enginePitch += w(p.enginePitch - p.engineTarget) < 0 ? 2 : -2;
        int period = tables.word0((shieldMode != 0 ? ENGINE_PITCH_45 : ENGINE_PITCH_13) + p.enginePitch);
        if (p.engineVol != 0x20) p.engineVol += 2;
        if (sound.update(p.engineChannel, p.engineSeq, period, p.engineVol) != 0) {
            int h = sound.play(p.engineSfx(), period, p.engineVol);
            p.engineChannel = h;
            p.engineSeq = sound.seq(h, period);
        }
    }

    private void steer(Player p) {
        int d = p.input;
        int s = w(p.y - scrollY);
        int target = 0x1a;
        if ((d & UP) != 0) {
            s += p.vSpeed;
            target = 0x12;
        }
        if (s >= screenYMax) s = screenYMax;
        if ((d & DOWN) != 0) {
            s -= p.vSpeed;
            target = 0x28;
        }
        if (s < screenYMin) s = screenYMin;
        p.y = w(s + scrollY);
        int dir = ((d & LEFT) != 0 ? -1 : 0) + ((d & RIGHT) != 0 ? 1 : 0);
        int st = bank.next(p.bank, dir);
        int dx = bank.dx(st, p.speed);
        p.x = w(p.x + dx);
        if (dx != 0) target -= 2 * Math.abs(dx);
        p.banking = st != Bank.CENTRE;
        if (p.x <= xMin) p.x = xMin;
        if (p.x >= xMax) p.x = xMax;
        if (keepOnScreen && narrowMode == 0) {
            int g = w((scrollX >>> 1) - p.x + 15);
            if (g > 0) p.x = w(p.x + g);
            else if (w(g + 228) < 0) p.x = w(p.x + g + 228);
        }
        p.bank = st;
        p.engineTarget = target;
        engineSound(p);
    }

    /** Data-block offsets: explosion frames of a ship (levels 1-3 / 4-5), plane frames by bank state, loop table. */
    private static final int EXPLOSION_FRAMES_13 = Tables.offset("explosion.frames.13"),
            EXPLOSION_FRAMES_45 = Tables.offset("explosion.frames.45"), BANK_FRAMES = Tables.offset("bank.records"),
            LOOP_TABLE = Tables.offset("loop.records");

    /** End-of-tick step of a ship: hit boxes, loop motion, blinking, explosion (and its sprite records). */
    private void draw(Player p) {
        if (p.death >= 4) {
            p.drawFlag = 0;
            int table = shieldMode != 0 ? EXPLOSION_FRAMES_45 : EXPLOSION_FRAMES_13;
            display.ground(Display.BANK_PLAYER, p.x, p.y, tables.word0(table + ((p.death - 4) & ~3) + p.pid));
            int pairs = shieldMode != 0 ? EXPLOSION_45 : EXPLOSION_13;
            if (((p.death - 4) >> 2) + 1 >= pairs) playerDeath(p);
            return;
        }
        p.contactEnabled = true;
        int[] b = level.playerBox(1);
        int[] a = level.playerBox(p.x != p.prevX ? 3 : 2);
        p.boxB[0] = w(b[0] + p.x);
        p.boxB[1] = w(b[1] + p.x);
        p.boxB[2] = w(b[2] + p.y);
        p.boxB[3] = w(b[3] + p.y);
        p.boxA[0] = w(a[0] + p.x);
        p.boxA[1] = w(a[1] + p.x);
        p.boxA[2] = w(a[2] + p.y);
        p.boxA[3] = w(a[3] + p.y);
        if (p.loopIndex >= 0) {
            if (shieldMode != 0) {
                if (p.loopIndex == 0x3c8) {
                    p.loopIndex = -1;
                    p.invulnTimer = 50;
                } else {
                    p.invulnTimer = 0;
                    if (p.shieldAnim == 12) p.shieldAnim = 0;
                    display.ground(Display.BANK_PLAYER, p.x, p.y, 0x211 + p.shieldAnim++);
                    setGlobal(0x4ec, 1);                // the shield is a light source
                }
            } else {
                loopStep(p);
                return;
            }
        }
        int frame = tables.word0(BANK_FRAMES + p.bank + p.pid);
        if (p.death >= 0) {
            p.drawFlag = 0;
            if (shieldMode != 0) shipRecords(p, frame, 1, 0x8000);
            else shipRecords(p, frame, 1, 0);
            return;
        }
        if (p.invulnTimer != 0) {
            p.invulnTimer--;
            if (p.invulnTimer == 0) {
                shipRecords(p, frame, 1, 0x8000);
                return;
            }
            if ((p.invulnTimer & 1) == 0) {         // hidden this tick
                p.drawFlag = 1;
                if (shieldMode != 0 && (p.animCounter & 3) == 3) p.animCounter++;
                p.animCounter++;
                return;
            }
        }
        drawWithFlag(p, frame, 1);
    }

    /** Drawing with the hit-flash request: negative = white once (then skip one contact), positive = skip once. */
    private void drawWithFlag(Player p, int frame, int shadow) {
        if (p.drawFlag == 0) {
            shipRecords(p, frame, shadow, 0);
        } else if (w(p.drawFlag) > 0) {
            if (shieldMode == 0) p.animCounter++;
            p.drawFlag = 0;
            if (p.invulnTimer != 0) shipRecords(p, frame, shadow, 0);
        } else {
            int flag = p.drawFlag & 0xffff;
            p.drawFlag = 1;
            shipRecords(p, frame, shadow, flag);
        }
    }

    /**
     * Display only: the sprite records of a ship. Levels 1-3: plane, then the propeller (shadow 1) or its other
     * set (shadow -1) by the animation counter; levels 4-5: plane, then its propeller frame by the counter
     * (phase 3 skipped). Flag 0x8000 = white silhouette.
     */
    private void shipRecords(Player p, int frame, int shadow, int flag) {
        display.ground(Display.BANK_PLAYER, p.x, p.y, frame | flag);
        if (shieldMode != 0) {
            int alt = tables.word0(BANK_FRAMES + p.bank + 0x12 + p.pid);
            int k = p.animCounter & 3;
            if (k == 3) {
                k = 0;
                p.animCounter++;
            }
            display.ground(Display.BANK_PLAYER, p.x, p.y, (alt + k) | flag);
        } else if (shadow != 0) {
            int s = (p.animCounter & 3) + 0x69 - (shadow < 0 ? 4 : 0);
            display.ground(Display.BANK_PLAYER, p.x, p.y, s | flag);
        }
        p.animCounter++;
    }

    /** Plane frame and propeller kind of a loop table entry (display). */
    private void loopRecords(Player p, int at) {
        drawWithFlag(p, tables.word0(LOOP_TABLE + at + p.pid), tables.word0(LOOP_TABLE + at + 6));
    }

    private void loopStep(Player p) {
        if (exitFlight != 0 || p.loopIndex >= Loop.FLIGHT_START) {
            flightStep(p);
            return;
        }
        int at = p.loopIndex;
        int s = w(p.y - scrollY) + loop.dy(p.loopIndex);
        if (p.loopIndex < Loop.CLIMB_END) {
            if (s >= screenYMax - 24) p.loopIndex = Loop.CLIMB_CUT;
        } else if (p.loopIndex < Loop.DIVE_END) {
            if (s < 42) p.loopIndex = Loop.DIVE_CUT;
        }
        p.y = w(s + scrollY);
        loopRecords(p, at);
        if (p.loopIndex == Loop.LAST) {
            p.invulnTimer += 175;
            p.loopIndex = -1;
            p.bank = Bank.CENTRE;
        }
    }

    /**
     * Automatic flight (and the second part of the loop table it uses): the entry of the current index moves the
     * ship, then the index jumps to the start of the second part, or is held near the climb while the flight
     * lasts (or until the ship is low enough); the reverse scroll speed adds to the climb.
     */
    private void flightStep(Player p) {
        int at = p.loopIndex;
        int s = w(w(p.y - scrollY) + loop.flightDy(at));
        if (w(at - Loop.FLIGHT_START) < 0) {
            p.loopIndex = Loop.FLIGHT_START - 8;
        } else if (w(at - Loop.FLIGHT_HOLD - 8) >= 0 && (exitFlight != 0 || w(s - 42) >= 0)) {
            p.loopIndex = Loop.FLIGHT_HOLD;
        }
        p.yFraction ^= 0x8000;
        p.y = w(s + scrollY + ((reverseSpeed & 0xffff) >>> 3));
        loopRecords(p, at);
        if (loop.flightEnds(at)) {
            p.invulnTimer += 175;
            p.loopIndex = -1;
            p.bank = Bank.CENTRE;
        }
    }

    private void playerDeath(Player p) {
        p.death = -1;
        if (cheat) {
            p.energy = 18;
            p.loops = 3;
            p.invulnTimer = 75;
            return;
        }
        p.lives--;
        if (p.lives < 0) {
            p.lives = 0;
            gameMode &= ~(1 << p.bit);
            if (records.size() < 8) records.add(new int[]{Bcd.decimal6(p.score), p.pid});
        } else {
            p.energy = 18;
        }
        scoreTotal = 0;
        timeCounter = 0;
        p.specialDelay = p.gunDelay = p.gunBurst = p.podDelay = p.podBurst = 0;
        p.bank = Bank.CENTRE;
        p.spreadCycle = 0;
        p.invulnTimer = 75;
        p.animCounter = 1;
        p.loops = Math.max(p.loops, 3);
        p.tokens--;
        if (p.tokens == 2) return;
        if (p.tokens <= 0) {
            if (p.tokens < 0) {
                p.tokens = 0;
                if (p.width != 0) p.width -= 4;
                p.special = -1;
            }
            if (p.podA != 0) p.podA = 0;
            else if (p.podB != 0) p.podB = 0;
        }
        while (minGun < p.gun) p.gun -= 16;
        if (p.spread != 0) p.spread -= 8;
    }

    void addScore(Player p, int bcd) {
        p.score = Bcd.add(p.score, bcd);
        if (p.score >= p.nextLifeScore) {
            p.nextLifeScore = Bcd.add(p.nextLifeScore, 0x10000);
            if (p.lives != 9) p.lives++;
            sound.play(0x220, 0x190, 0x30);
        }
    }

    // =============================================================================================
    // bombs, flash

    private void bombRequests() {
        if (bombRequest < 0) {
            shake = 0x20;
            flash = 8;
            bombRequest = 0;
        } else if (bombRequest > 0 && bombActive == 0) {
            shake = 0x2c;
            bombRequest = 0;
            bombActive = 1;
            flash = 0x28;
        }
    }

    private void flashShakeBomb() {
        if (flash == 6) {
            if (bombActive != 0) flash++;
            else bombActive++;
        }
        int n = shake & 0x7fff;
        shakeShift = 0;
        if (n != 0) {
            shake = w(shake - 1);
            shakeShift = shakeJitter(n - 1);
        }
        if (flash != 0) {
            flash = w(flash - 1);
            if (w(flash << 5) >= 0x400) shake = 0x8020 - 0x10000;
        }
        stormStep();
    }

    /** Data-block offset of the screen-shake amplitude table (one word per remaining shake tick). */
    private static final int SHAKE_TABLE = Tables.offset("shake");

    /**
     * Display only: horizontal jitter of the playfield (half pixels) during a screen shake, from the fine
     * scroll value of the tick: the fraction within 32 half pixels is pulled toward 0 or 32 by a decaying factor.
     */
    private int shakeJitter(int k) {
        int fine = 0xffff - ((scrollX - 1) & 63);
        int d = w(-(fine & 31) + tables.word0(SHAKE_TABLE + 2 * k));
        d = w(w(k * d) >> 6);
        return ((fine + d) & 0x7f) - (fine & 0x7f);
    }

    /** Data-block offset of the lightning code list (pairs: code, wait). */
    private static final int LIGHTNING = Tables.offset("lightning");

    /**
     * The storm blend counter (scripts start it), then above 0x400 the lightning sequence: a list of codes
     * (0 = wait, 1..3 = flash strength, negative = end) read through two script globals (index, wait).
     */
    private void stormStep() {
        int d = storm;
        if (d == 0) return;
        if (d > 0 && d - 1 > 0x400) {
            int index = global(0x8fe);
            if (index == 0) return;
            int wait = global(0x8fc);
            if (wait != 0) {
                setGlobal(0x8fc, wait - 1);
                return;
            }
            setGlobal(0x8fe, index + 2);
            lightningPrev = lightningCode;
            lightningCode = tables.word0(LIGHTNING + index);
            lightningReads++;
            if (lightningCode < 0) setGlobal(0x8fe, 0);
            else if (lightningCode == 0) {
                setGlobal(0x8fc, tables.word0(LIGHTNING + 2 + index));
                setGlobal(0x8fe, global(0x8fe) + 2);
            } else if (lightningCode == 2) {
                if (lightningPrev != 3) sound.play(0xff00, 0x474, 0x18);      // distant thunder
            } else if (lightningCode >= 3) {
                sound.play(0xff00, 0x3e8, 0x40);                              // close thunder
            }
            return;
        }
        storm = w(storm + 1);
    }

    // =============================================================================================
    // fields addressed by the scripts

    int global(int off) {
        return switch (off) {
            case 0x32a -> credits;
            case 0x330 -> reverseSpeed;
            case 0x332 -> ffSpeed;
            case 0x334 -> narrowMode;
            case 0x336 -> xMin;
            case 0x338 -> xMax;
            case 0x33c -> screenYMax;
            case 0x33e -> screenYMin;
            case 0x340 -> scrollY;
            case 0x344 -> scrollYTop;
            case 0x348 -> scrollX;
            case 0x350 -> mapLoopOffset;
            case 0x354 -> mapLoopPoint;
            case 0x358 -> scrollReverse;
            case 0x35a -> scrollMode;
            case 0x3ae -> flash;
            case 0x3b0 -> shake;
            case 0x3b2 -> bombActive;
            case 0x3ba -> bombRequest;
            case 0x3c2 -> difficultyBias;
            case 0x3c4 -> difficulty;
            case 0x3e0 -> randomA;
            case 0x3e2 -> randomB;
            case 0x3e4 -> randomC;
            case 0x3fc -> w(nextSpawnVX >> 16);
            case 0x3fe -> w(nextSpawnVX);
            case 0x400 -> w(nextSpawnVY >> 16);
            case 0x402 -> w(nextSpawnVY);
            case 0x5de -> bossBarState;
            case 0x5e8 -> levelEndFlag;
            case 0x8f0, 0x8f2 -> beamObject == null ? 0 : 1;
            case 0x8f4 -> bossMax;
            case 0x8f6 -> bossEnergy;
            case 0x900 -> storm;
            case 0x906 -> shieldMode;
            case 0x908 -> levelNumber;
            case 0x924 -> exitFlight;
            default -> w(scriptGlobals.getOrDefault(off, 0));
        };
    }

    void setGlobal(int off, int v) {
        v = w(v);
        switch (off) {
            case 0x32a -> credits = v;
            case 0x330 -> reverseSpeed = v;
            case 0x332 -> ffSpeed = v;
            case 0x334 -> narrowMode = v;
            case 0x336 -> xMin = v;
            case 0x338 -> xMax = v;
            case 0x33c -> screenYMax = v;
            case 0x33e -> screenYMin = v;
            case 0x340 -> scrollY = v;
            case 0x344 -> scrollYTop = v;
            case 0x348 -> scrollX = v;
            case 0x350 -> mapLoopOffset = v;
            case 0x354 -> mapLoopPoint = v;
            case 0x358 -> scrollReverse = v;
            case 0x35a -> scrollMode = v;
            case 0x3ae -> flash = v;
            case 0x3b0 -> shake = v;
            case 0x3b2 -> bombActive = v;
            case 0x3ba -> bombRequest = v;
            case 0x3c2 -> difficultyBias = v;
            case 0x3c4 -> difficulty = v;
            case 0x3e0 -> randomA = v;
            case 0x3e2 -> randomB = v;
            case 0x3e4 -> randomC = v;
            case 0x3fc -> nextSpawnVX = (v << 16) | (nextSpawnVX & 0xffff);
            case 0x3fe -> nextSpawnVX = (nextSpawnVX & 0xffff0000) | (v & 0xffff);
            case 0x400 -> nextSpawnVY = (v << 16) | (nextSpawnVY & 0xffff);
            case 0x402 -> nextSpawnVY = (nextSpawnVY & 0xffff0000) | (v & 0xffff);
            case 0x5de -> bossBarState = v;
            case 0x5e8 -> levelEndFlag = v;
            case 0x8f0, 0x8f2 -> {
                if (v == 0) beamObject = null;
            }
            case 0x8f4 -> bossMax = v;
            case 0x8f6 -> bossEnergy = v;
            case 0x900 -> storm = v;
            case 0x906 -> shieldMode = v;
            case 0x908 -> levelNumber = v;
            case 0x924 -> exitFlight = v;
            default -> scriptGlobals.put(off, v);
        }
    }

    // =============================================================================================

    public State state() {
        return state;
    }

    /** Level-end request: negative when the final boss escaped (the short ending), positive otherwise. */
    public int levelEndFlag() {
        return levelEndFlag;
    }

    /**
     * High-score candidates {score, player 0/2}: the players who ran out of lives during the whole game, plus, with
     * {@code withActive} (after the last level), the players still in play.
     */
    public List<int[]> scoreRecords(boolean withActive) {
        List<int[]> out = new ArrayList<>();
        for (int[] r : records) out.add(r.clone());
        if (withActive) {
            for (Player p : players) {
                if (inPlay(p)) out.add(new int[]{Bcd.decimal6(p.score), p.pid});
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** The game is paused (the pause plate is shown, the sound is silent). */
    public boolean paused() {
        return paused;
    }

    /** Game-over dim 0..0x100 (palette toward the level's sepia colours). */
    public int dim() {
        return dimActive ? dim : 0;
    }

    /** The sound requested by the game: four channels, read by the audio output after each step. */
    public Sound sound() {
        return sound;
    }

    public int level() {
        return levelNumber;
    }

    public boolean isDemo() {
        return demo;
    }

    /** World x of the first 16-pixel column of the playfield buffer (display). */
    int coarseX() {
        return w(w((w(scrollX - 1) >> 5) * 2) << 3);
    }

    // ---------------------------------------------------------------------------------------------
    // read-only view for a renderer

    /** Display-only state (sprite records, particles, background ring...). */
    public Display display() {
        return display;
    }

    /** Graphics block (3 or 4) of the boss drawn with hardware sprites, 0 = none. */
    public int spriteBoss() {
        return spriteBossOwner == null ? 0 : spriteBossBlock;
    }

    /** Displayed world x of the object the sprite boss is attached to. */
    public int spriteBossX() {
        return spriteBossOwner == null ? 0 : spriteBossOwner.dispXi();
    }

    /** Displayed world y of the object the sprite boss is attached to. */
    public int spriteBossY() {
        return spriteBossOwner == null ? 0 : spriteBossOwner.dispYi();
    }

    /**
     * Sprite boss animation words: 0..2 = states of its animated parts (meaning per boss), 3 = byte offset of the
     * frame shown (final boss).
     */
    public int spriteBossWord(int i) {
        return global(0x3f0 + 2 * i);
    }

    /** Number of times the sprite boss parts were reset by an attach (the renderer redraws them all after one). */
    public int spriteBossResets() {
        return spriteBossResets;
    }

    /** Display line (0x2c = screen row 0) from which hardware sprites pass behind the scenery, -1 = none. */
    public int spriteSplitLine() {
        return spriteSplitLine;
    }

    /** A copy of a data block (index 0..5 of the block table) of the level graphics file, null if none. */
    public byte[] graphicsBlock(int index) {
        return level.graphicsBlock(index);
    }

    /** The last {@link #step()} ran a logic tick (the playfield is redrawn only then). */
    public boolean ticked() {
        return ticked;
    }

    /** World y of the bottom screen line. */
    public int scrollY() {
        return scrollY;
    }

    /** World y of the top screen line. */
    public int scrollTop() {
        return scrollYTop;
    }

    /** Horizontal scroll in half pixels (1..0x100): the first visible world x is (scrollX - 1) / 2. */
    public int scrollX() {
        return scrollX;
    }

    public boolean playing(int player) {
        return inPlay(players[player]);
    }

    /** Score of a player (8 BCD digits). */
    public int score(int player) {
        return players[player].score;
    }

    public int lives(int player) {
        return players[player].lives;
    }

    public int loops(int player) {
        return players[player].loops;
    }

    /** Weapon tokens of a player (0..3). */
    public int tokens(int player) {
        return players[player].tokens;
    }

    /** Shield energy of a player (0..18). */
    public int energy(int player) {
        return players[player].energy;
    }

    /** The boss gauge replaces the players' plate of the panel. */
    public boolean bossBar() {
        return bossBarState != 0;
    }

    public int bossEnergy() {
        return bossEnergy;
    }

    public int bossMax() {
        return bossMax;
    }

    /** White flash counter (bombs, scripts). */
    public int flash() {
        return flash;
    }

    /** Storm blend counter (0 = none; above 0x400 the lightning codes run). */
    public int storm() {
        return storm;
    }

    /** Current lightning code: 0 or less = storm colours, 1..2 = partial flash, 3 and more = lightning. */
    public int lightningCode() {
        return lightningCode;
    }

    /** Number of lightning codes read so far: the lightning colours change when it changes. */
    public int lightningReads() {
        return lightningReads;
    }

    /** Screen shake of the last tick: playfield offset in half pixels. */
    public int shakeShift() {
        return shakeShift;
    }

    /** Levels 4 and 5: the light layer is shown over the playfield. */
    public boolean lightLayer() {
        return shieldMode != 0;
    }

    /** Light planes shown: 6 = none, 7 = lit areas, 8 = lit areas and light sources. */
    public int lightPlanes() {
        if (global(0x3f8) != 0) return 6;
        if (levelNumber == 5) return 7;
        return global(0x4f0) != 0 ? 8 : 7;
    }

    /**
     * Light mask bit at a screen line and x (x 0 = world x of the 32-pixel column of the scroll); plane 1 = the
     * second plane (light sources), stored 384 pixels further on the same line.
     */
    public boolean lit(int line, int x, int plane) {
        return light.bit(line, x + 384 * plane);
    }

    /** Credits left. */
    public int credits() {
        return credits;
    }

    /** The world state in the trace format compared with the reference (see {@code LockstepTest}). */
    public String traceLine(int frame) {
        StringBuilder s = new StringBuilder(256);
        s.append("f=").append(frame).append(" st=").append(state)
                .append(" sy=").append(scrollY).append(" sx=").append(scrollX)
                .append(" rnd=").append(Fixed.uw(randomA));
        for (int i = 0; i < 2; i++) {
            Player p = players[i];
            s.append(" | P").append(i + 1);
            if (!inPlay(p)) {
                s.append(" off");
                continue;
            }
            s.append(" x=").append(p.x).append(" y=").append(p.y)
                    .append(" score=").append(Integer.toHexString(p.score))
                    .append(" lives=").append(p.lives).append(" loops=").append(p.loops)
                    .append(" energy=").append(p.energy).append(" gun=").append(p.gun)
                    .append(" death=").append(p.death).append(" bank=").append(p.bank);
        }
        s.append(" | E");
        for (Enemy e = enemies.head; e != null; e = e.next) {
            s.append(' ').append(e.xi()).append(',').append(e.yi()).append(',').append(e.energy)
                    .append(',').append(Integer.toHexString(e.flags & 0xffff));
        }
        return s.toString();
    }
}
