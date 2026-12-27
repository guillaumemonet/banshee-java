package fr.eloane.banshee.engine;

import java.util.List;

/**
 * How a game or a demo ended, for the title screen.
 *
 * @param outcome     quit, game over or game completed
 * @param level       last level played (1..5)
 * @param demo        an attract-mode demo
 * @param bossEscaped the last level ended with the final boss escaping (the short ending), not destroyed
 * @param scores      final scores of the players (score, player)
 * @param difficulty  -1 easy, 0 normal, 1 hard
 */
public record GameResult(Outcome outcome, int level, boolean demo, boolean bossEscaped, List<int[]> scores,
                         int difficulty) {

    public enum Outcome { QUIT, GAME_OVER, GAME_COMPLETE }
}
