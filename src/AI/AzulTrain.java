package AI;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Command-line entry point for generating self-play games and training a model.
 */
public final class AzulTrain {
  private AzulTrain() {}

  public static void main(String[] args) throws IOException {
    if (args.length > 0 && "nnue-paper".equals(args[0])) {
      trainPaperNnue(Arrays.copyOfRange(args, 1, args.length));
      return;
    }
    if (args.length > 0 && "nnue".equals(args[0])) {
      trainNnue(Arrays.copyOfRange(args, 1, args.length));
      return;
    }
    if (args.length < 1 || args.length > 5) {
      System.err.println("Usage: AzulTrain <model-directory> [batches] [games-per-batch]"
          + " [simulations-per-move] [seed]");
      System.err.println("       AzulTrain nnue <model-directory> [batches] [games-per-batch]"
          + " [search-depth|round] [seed]");
      System.err.println("       " + paperUsage());
      System.exit(2);
    }
    Path modelDirectory = Path.of(args[0]);
    int batches = parseInt(args, 1, 2, "batches");
    int gamesPerBatch = parseInt(args, 2, 10, "games-per-batch");
    int simulationsPerMove = parseInt(args, 3, 100, "simulations-per-move");
    long seed = args.length > 4 ? Long.parseLong(args[4]) : 42L;

    try (AzulPolicyValueNetwork network = new AzulPolicyValueNetwork()) {
      new AzulSelfPlayTrainer().train(
          network, batches, gamesPerBatch, simulationsPerMove, 2, seed);
      network.save(modelDirectory);
    }
    System.out.println("Saved trained Azul model to " + modelDirectory.toAbsolutePath());
  }

  private static void trainPaperNnue(String[] args) throws IOException {
    if (args.length < 1 || args.length > 6) {
      throw new IllegalArgumentException(paperUsage());
    }
    int rounds = parseInt(args, 1, 3, "rounds");
    int games = parseInt(args, 2, 128, "games-per-round");
    AzulSearchDepth depth = parseSearchDepth(args);
    long seed = args.length > 4 ? Long.parseLong(args[4]) : 42L;
    AzulPaperNetwork.Architecture architecture = args.length > 5
        ? AzulPaperNetwork.Architecture.parse(args[5]) : AzulPaperNetwork.Architecture.BASELINE;
    new AzulPaperTrainer().train(Path.of(args[0]), Path.of("models"), rounds, games, depth,
        seed, architecture);
  }

  private static String paperUsage() {
    return "AzulTrain nnue-paper <model-directory> [rounds] [games-per-round]"
        + " [search-depth|round] [seed] [baseline|wide|compact]";
  }

  private static void trainNnue(String[] args) throws IOException {
    if (args.length < 1 || args.length > 5) {
      throw new IllegalArgumentException("Usage: AzulTrain nnue <model-directory> [batches]"
          + " [games-per-batch] [search-depth|round] [seed]");
    }
    Path directory = Path.of(args[0]);
    int batches = parseInt(args, 1, 2, "batches");
    int gamesPerBatch = parseInt(args, 2, 10, "games-per-batch");
    AzulSearchDepth depth = parseSearchDepth(args);
    long seed = args.length > 4 ? Long.parseLong(args[4]) : 42L;
    new AzulNnueTrainer().train(directory, batches, gamesPerBatch, depth, seed);
    System.out.println("Saved trained Azul NNUE model to " + directory.toAbsolutePath());
  }

  private static AzulSearchDepth parseSearchDepth(String[] args) {
    return args.length > 3 ? AzulSearchDepth.parse(args[3])
        : AzulSearchDepth.fixed(AzulAlphaBeta.DEFAULT_DEPTH);
  }

  private static int parseInt(String[] args, int index, int defaultValue, String name) {
    if (args.length <= index) {
      return defaultValue;
    }
    int value = Integer.parseInt(args[index]);
    if (value < 1) {
      throw new IllegalArgumentException(name + " must be positive");
    }
    return value;
  }
}
