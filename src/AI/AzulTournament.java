package AI;

import Model.AzulModel;
import ai.djl.MalformedModelException;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Runs reproducible two-player matches between policy/value evaluators.
 */
public final class AzulTournament {
  public static void main(String[] args) throws IOException, MalformedModelException {
    if (args.length < 2 || args.length > 5) {
      throw new IllegalArgumentException(
          "Usage: AzulTournament <model-directory|uniform> <model-directory|uniform>"
              + " [seed-pairs] [simulations-per-move] [seed]");
    }
    int seedPairs = args.length > 2 ? Integer.parseInt(args[2]) : 10;
    int simulations = args.length > 3 ? Integer.parseInt(args[3]) : 100;
    long seed = args.length > 4 ? Long.parseLong(args[4]) : 42L;
    if (seedPairs < 1 || simulations < 1) {
      throw new IllegalArgumentException("Seed pairs and simulations must be positive");
    }

    AzulTournament tournament = new AzulTournament();
    try (AzulPolicyValueNetwork first = loadAgent(args[0]);
         AzulPolicyValueNetwork second = loadAgent(args[1])) {
      AzulMcts.Evaluator a = first == null ? AzulMcts.uniformEvaluator() : first::predict;
      AzulMcts.Evaluator b = second == null ? AzulMcts.uniformEvaluator() : second::predict;
      long[] results = new long[3];
      for (int pair = 0; pair < seedPairs; pair++) {
        long gameSeed = seed + pair;
        int forward = tournament.play(a, b, simulations, gameSeed).getWinner();
        int reversed = tournament.play(b, a, simulations, gameSeed).getWinner();
        results[forward < 0 ? 2 : forward]++;
        results[reversed < 0 ? 2 : 1 - reversed]++;
      }
      System.out.printf("%d games across %d seeds%n", 2L * seedPairs, seedPairs);
      System.out.printf("A (%s) wins %d%nB (%s) wins %d%nDraws %d%n",
          args[0], results[0], args[1], results[1], results[2]);
    }
  }

  private static AzulPolicyValueNetwork loadAgent(String argument)
      throws IOException, MalformedModelException {
    return "uniform".equals(argument) ? null : AzulPolicyValueNetwork.load(Path.of(argument));
  }

  public MatchResult play(
      AzulMcts.Evaluator playerZero,
      AzulMcts.Evaluator playerOne,
      int simulationsPerMove,
      long seed) {
    if (playerZero == null || playerOne == null || simulationsPerMove < 1) {
      throw new IllegalArgumentException("Evaluators and a positive simulation count are required");
    }
    AzulModel game = new AzulModel(2, true, seed);
    AzulMcts[] agents = {
        new AzulMcts(playerZero, simulationsPerMove, seed ^ 0x243F6A8885A308D3L),
        new AzulMcts(playerOne, simulationsPerMove, seed ^ 0x13198A2E03707344L)
    };

    while (!game.isGameOver()) {
      if (game.isRoundOver()) {
        game.finishRound();
        continue;
      }
      agents[game.getCurrentPlayer()].search(game).getAction().apply(game);
    }
    int scoreZero = game.getPlayerBoard(0).getScore();
    int scoreOne = game.getPlayerBoard(1).getScore();
    int winner = scoreZero == scoreOne ? -1 : (scoreZero > scoreOne ? 0 : 1);
    return new MatchResult(winner, scoreZero, scoreOne);
  }

  public static final class MatchResult {
    private final int winner;
    private final int scoreZero;
    private final int scoreOne;

    MatchResult(int winner, int scoreZero, int scoreOne) {
      this.winner = winner;
      this.scoreZero = scoreZero;
      this.scoreOne = scoreOne;
    }

    public int getWinner() {
      return winner;
    }

    public int getScoreZero() {
      return scoreZero;
    }

    public int getScoreOne() {
      return scoreOne;
    }
  }
}
