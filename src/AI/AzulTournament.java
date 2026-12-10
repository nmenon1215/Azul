package AI;

import Model.AzulModel;
import ai.djl.MalformedModelException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.LongFunction;

/**
 * Runs reproducible two-player matches between Azul agents.
 */
public final class AzulTournament {
  public static void main(String[] args) throws IOException, MalformedModelException {
    boolean roundRobin = args.length > 0 && "round-robin".equals(args[0]);
    if (roundRobin ? args.length < 7 : args.length < 2 || args.length > 6) {
      throw new IllegalArgumentException(
          "Usage: AzulTournament <agent> <agent>"
              + " [seed-pairs] [simulations-per-move] [seed] [nnue-search-depth]\n"
              + "       AzulTournament round-robin <seed-pairs> <simulations-per-move> <seed>"
              + " <nnue-search-depth> <agent> <agent> [agent ...]\n"
              + "Agents: model-directory, uniform, heuristic, or paper-heuristic\n"
              + "Prefix alpha-beta agents with round: for exact current-round search");
    }
    int offset = roundRobin ? 1 : 2;
    String[] entrants = roundRobin ? Arrays.copyOfRange(args, 5, args.length) : Arrays.copyOf(args, 2);
    int seedPairs = args.length > offset ? Integer.parseInt(args[offset]) : 10;
    int simulations = args.length > offset + 1 ? Integer.parseInt(args[offset + 1]) : 100;
    long seed = args.length > offset + 2 ? Long.parseLong(args[offset + 2]) : 42L;
    int depth = args.length > offset + 3 ? Integer.parseInt(args[offset + 3]) : AzulAlphaBeta.DEFAULT_DEPTH;
    if (seedPairs < 1 || simulations < 1 || depth < 1) {
      throw new IllegalArgumentException("Seed pairs, simulations, and search depth must be positive");
    }

    Agent[] agents = new Agent[entrants.length];
    Standing[] standings = new Standing[entrants.length];
    try {
      for (int i = 0; i < agents.length; i++) {
        agents[i] = loadAgent(entrants[i], depth);
        standings[i] = new Standing(entrants[i]);
      }
      for (int first = 0; first < agents.length; first++) {
        for (int second = first + 1; second < agents.length; second++) {
          Agent a = agents[first];
          Agent b = agents[second];
          DuelResult result = duel(gameSeed -> a.moves(simulations, gameSeed),
              gameSeed -> b.moves(simulations, gameSeed), seedPairs, seed);
          System.out.println(result.describe(entrants[first], entrants[second]));
          standings[first].add(result.aWins(), result.bWins(), result.draws());
          standings[second].add(result.bWins(), result.aWins(), result.draws());
        }
      }
      if (roundRobin) {
        Arrays.sort(standings, Comparator.comparingLong(Standing::points).reversed());
        System.out.println("Round-robin standings");
        for (Standing standing : standings) {
          System.out.printf(Locale.ROOT, "%s | %d wins, %d losses, %d draws | %.1f%%%n",
              standing.name, standing.wins, standing.losses, standing.draws, standing.score() * 100);
        }
      }
    } finally {
      for (Agent agent : agents) {
        if (agent != null) {
          agent.close();
        }
      }
    }
  }

  private static Agent loadAgent(String argument, int depth)
      throws IOException, MalformedModelException {
    String prefix = "round:";
    boolean exactRound = argument.startsWith(prefix);
    if (exactRound) {
      argument = argument.substring(prefix.length());
      if (argument.isEmpty() || "uniform".equals(argument)) {
        throw new IllegalArgumentException("round: requires an alpha-beta agent");
      }
    }
    AzulSearchDepth searchDepth = exactRound ? AzulSearchDepth.ROUND : AzulSearchDepth.fixed(depth);
    if ("uniform".equals(argument)) {
      return new Agent(null, null);
    }
    if ("heuristic".equals(argument)) {
      return new Agent(new AzulAlphaBeta(AzulNnue.initialize(0L), searchDepth), null);
    }
    if ("paper-heuristic".equals(argument)) {
      return new Agent(AzulAlphaBeta.forPaperProjection(searchDepth), null);
    }
    Path directory = Path.of(argument);
    if (Files.isRegularFile(directory.resolve(AzulNnue.CHECKPOINT))) {
      return new Agent(new AzulAlphaBeta(AzulNnue.load(directory), searchDepth), null);
    }
    if (exactRound) {
      throw new IllegalArgumentException("round: requires an NNUE checkpoint or heuristic agent");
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
    int outcome = Integer.compare(scoreZero, scoreOne);
    if (outcome == 0) {
      outcome = AzulGameResult.from(game, 0).outcome();
    }
    int winner = outcome == 0 ? -1 : (outcome > 0 ? 0 : 1);
    return new MatchResult(winner, scoreZero, scoreOne);
  }

  static DuelResult duel(AzulAlphaBeta first, AzulAlphaBeta second, int seedPairs, long seed) {
    return duel(ignored -> first::chooseMove, ignored -> second::chooseMove, seedPairs, seed);
  }

  private static DuelResult duel(LongFunction<Function<AzulModel, AzulAction>> first,
      LongFunction<Function<AzulModel, AzulAction>> second, int seedPairs, long seed) {
    AzulTournament tournament = new AzulTournament();
    long[] wins = new long[2];
    long draws = 0;
    MoveClock a = new MoveClock();
    MoveClock b = new MoveClock();
    for (int pair = 0; pair < seedPairs; pair++) {
      long gameSeed = seed + pair;
      long zeroSeed = gameSeed ^ 0x243F6A8885A308D3L;
      long oneSeed = gameSeed ^ 0x13198A2E03707344L;
      int forward = tournament.play(a.time(first.apply(zeroSeed)), b.time(second.apply(oneSeed)),
          gameSeed).getWinner();
      int reversed = tournament.play(b.time(second.apply(zeroSeed)), a.time(first.apply(oneSeed)),
          gameSeed).getWinner();
      if (forward < 0) {
        draws++;
      } else {
        wins[forward]++;
      }
      if (reversed < 0) {
        draws++;
      } else {
        wins[1 - reversed]++;
      }
    }
    return new DuelResult(wins[0], wins[1], draws, a.milliseconds(), b.milliseconds());
  }

  record DuelResult(long aWins, long bWins, long draws, double aMilliseconds, double bMilliseconds) {
    long aPoints() {
      return 2 * aWins + draws;
    }

    long bPoints() {
      return 2 * bWins + draws;
    }

    double aScore() {
      return aPoints() / (double) (aPoints() + bPoints());
    }

    String describe(String first, String second) {
      long games = aWins + bWins + draws;
      return String.format(Locale.ROOT,
          "%d games across %d seeds%nA (%s) wins %d%nB (%s) wins %d%nDraws %d%n"
              + "Match score A %.1f%% | B %.1f%%%nAverage move time A %.3f ms | B %.3f ms",
          games, games / 2, first, aWins, second, bWins, draws, aScore() * 100,
          (1.0 - aScore()) * 100, aMilliseconds, bMilliseconds);
    }
  }

  private static final class MoveClock {
    private long elapsed;
    private long moves;

    Function<AzulModel, AzulAction> time(Function<AzulModel, AzulAction> choose) {
      return game -> {
        long start = System.nanoTime();
        AzulAction action = choose.apply(game);
        elapsed += System.nanoTime() - start;
        moves++;
        return action;
      };
    }

    double milliseconds() {
      return moves == 0 ? 0.0 : elapsed / (1_000_000.0 * moves);
    }
  }

  private static final class Standing {
    private final String name;
    private long wins;
    private long losses;
    private long draws;

    Standing(String name) {
      this.name = name;
    }

    void add(long wins, long losses, long draws) {
      this.wins += wins;
      this.losses += losses;
      this.draws += draws;
    }

    long points() {
      return 2 * wins + draws;
    }

    double score() {
      return points() / (2.0 * (wins + losses + draws));
    }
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
