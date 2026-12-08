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
    if (args.length > 0 && "nnue".equals(args[0])) {
      trainNnue(Arrays.copyOfRange(args, 1, args.length));
      return;
    }
    if (args.length < 1 || args.length > 5) {
      System.err.println("Usage: AzulTrain <model-directory> [batches] [games-per-batch]"
          + " [simulations-per-move] [seed]");
      System.err.println("       AzulTrain nnue <model-directory> [batches] [games-per-batch]"
          + " [search-depth] [seed]");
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

  private static void trainNnue(String[] args) throws IOException {
    if (args.length < 1 || args.length > 5) {
      throw new IllegalArgumentException("Usage: AzulTrain nnue <model-directory> [batches]"
          + " [games-per-batch] [search-depth] [seed]");
    }
    Path directory = Path.of(args[0]);
    int batches = parseInt(args, 1, 2, "batches");
    int gamesPerBatch = parseInt(args, 2, 10, "games-per-batch");
    int depth = parseInt(args, 3, AzulAlphaBeta.DEFAULT_DEPTH, "search-depth");
    long seed = args.length > 4 ? Long.parseLong(args[4]) : 42L;
    new AzulNnueTrainer().train(directory, batches, gamesPerBatch, depth, seed);
    System.out.println("Saved trained Azul NNUE model to " + directory.toAbsolutePath());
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
