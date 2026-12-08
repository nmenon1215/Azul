package AI;

import Model.AzulModel;
import ai.djl.MalformedModelException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Function;

/**
 * Runs reproducible two-player matches between Azul agents.
 */
public final class AzulTournament {
  public static void main(String[] args) throws IOException, MalformedModelException {
    if (args.length < 2 || args.length > 6) {
      throw new IllegalArgumentException(
          "Usage: AzulTournament <model-directory|uniform|heuristic> <model-directory|uniform|heuristic>"
              + " [seed-pairs] [simulations-per-move] [seed] [nnue-search-depth]");
    }
    int seedPairs = args.length > 2 ? Integer.parseInt(args[2]) : 10;
    int simulations = args.length > 3 ? Integer.parseInt(args[3]) : 100;
    long seed = args.length > 4 ? Long.parseLong(args[4]) : 42L;
    int depth = args.length > 5 ? Integer.parseInt(args[5]) : AzulAlphaBeta.DEFAULT_DEPTH;
    if (seedPairs < 1 || simulations < 1 || depth < 1) {
      throw new IllegalArgumentException("Seed pairs, simulations, and search depth must be positive");
    }

    AzulTournament tournament = new AzulTournament();
    try (Agent first = loadAgent(args[0], depth);
         Agent second = loadAgent(args[1], depth)) {
      long[] results = new long[3];
      for (int pair = 0; pair < seedPairs; pair++) {
        long gameSeed = seed + pair;
        long zeroSeed = gameSeed ^ 0x243F6A8885A308D3L;
        long oneSeed = gameSeed ^ 0x13198A2E03707344L;
        int forward = tournament.play(first.moves(simulations, zeroSeed),
            second.moves(simulations, oneSeed), gameSeed).getWinner();
        int reversed = tournament.play(second.moves(simulations, zeroSeed),
            first.moves(simulations, oneSeed), gameSeed).getWinner();
        results[forward < 0 ? 2 : forward]++;
        results[reversed < 0 ? 2 : 1 - reversed]++;
      }
      System.out.printf("%d games across %d seeds%n", 2L * seedPairs, seedPairs);
      System.out.printf("A (%s) wins %d%nB (%s) wins %d%nDraws %d%n",
          args[0], results[0], args[1], results[1], results[2]);
    }
  }

  private static Agent loadAgent(String argument, int depth)
      throws IOException, MalformedModelException {
    if ("uniform".equals(argument)) {
      return new Agent(null, null);
    }
    if ("heuristic".equals(argument)) {
      return new Agent(new AzulAlphaBeta(AzulNnue.initialize(0L), depth), null);
    }
    Path directory = Path.of(argument);
    if (Files.isRegularFile(directory.resolve(AzulNnue.CHECKPOINT))) {
      return new Agent(new AzulAlphaBeta(AzulNnue.load(directory), depth), null);
    }
    return new Agent(null, AzulPolicyValueNetwork.load(directory));
  }

  public MatchResult play(
      AzulMcts.Evaluator playerZero,
      AzulMcts.Evaluator playerOne,
      int simulationsPerMove,
      long seed) {
    if (playerZero == null || playerOne == null || simulationsPerMove < 1) {
      throw new IllegalArgumentException("Evaluators and a positive simulation count are required");
    }
    return play(mctsMoves(playerZero, simulationsPerMove, seed ^ 0x243F6A8885A308D3L),
        mctsMoves(playerOne, simulationsPerMove, seed ^ 0x13198A2E03707344L), seed);
  }

  private MatchResult play(Function<AzulModel, AzulAction> playerZero,
      Function<AzulModel, AzulAction> playerOne, long seed) {
    AzulModel game = new AzulModel(2, true, seed);

    while (!game.isGameOver()) {
      if (game.isRoundOver()) {
        game.finishRound();
        continue;
      }
      Function<AzulModel, AzulAction> moves = game.getCurrentPlayer() == 0 ? playerZero : playerOne;
      moves.apply(game).apply(game);
    }
    int scoreZero = game.getPlayerBoard(0).getScore();
    int scoreOne = game.getPlayerBoard(1).getScore();
    int winner = scoreZero == scoreOne ? -1 : (scoreZero > scoreOne ? 0 : 1);
    return new MatchResult(winner, scoreZero, scoreOne);
  }

  private static Function<AzulModel, AzulAction> mctsMoves(
      AzulMcts.Evaluator evaluator, int simulations, long seed) {
    AzulMcts search = new AzulMcts(evaluator, simulations, seed);
    return game -> search.search(game).getAction();
  }

  private record Agent(AzulAlphaBeta alphaBeta, AzulPolicyValueNetwork policy)
      implements AutoCloseable {
    Function<AzulModel, AzulAction> moves(int simulations, long seed) {
      if (alphaBeta != null) {
        return alphaBeta::chooseMove;
      }
      return mctsMoves(policy == null ? AzulMcts.uniformEvaluator() : policy::predict, simulations, seed);
    }

    @Override
    public void close() {
      if (policy != null) {
        policy.close();
      }
    }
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
