package fr.eloane.banshee.engine;

/** Options chosen in the title menu, given to a game. */
public final class GameOptions {
    /** 0 = two buttons, 1 = mouse, 2 = one button. */
    public int controlP1, controlP2;
    public boolean keepPlayersOnScreen = true;
    public boolean splitPowerups = true;
    /** -1 easy, 0 normal, 1 hard. */
    public int difficulty;
    /** The original cheat (secret menu code): dying costs no life. Default from {@code -Dbanshee.cheat=true}. */
    public boolean infiniteLives = Boolean.getBoolean("banshee.cheat");
    /** Added by the port: players cannot be hurt. Default from {@code -Dbanshee.invincible=true}. */
    public boolean invincible = Boolean.getBoolean("banshee.invincible");
}
