package api;

import AI.AzulAction;
import AI.AzulAlphaBeta;
import AI.AzulMcts;
import AI.AzulNnue;
import AI.AzulPolicyValueNetwork;
import AI.AzulSearchDepth;
import AI.AzulStateEncoder;
import Model.AzulModel;
import ai.djl.MalformedModelException;
import api.GameDtos.AiModelOption;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

final class AiOpponent implements AutoCloseable {
  private static final Path MODELS_DIRECTORY = Path.of("models");
  private static final AiModelOption UNIFORM = new AiModelOption("uniform", "Uniform MCTS", false);
  private static final int SIMULATIONS_PER_MOVE = 100;

  private final AiModelOption option;
  private final AzulPolicyValueNetwork network;
  private final AzulMcts.Evaluator evaluator;
  private final AzulAlphaBeta alphaBeta;
  private final boolean exactRound;
  private final long seed = new Random().nextLong();

  private AiOpponent(AiModelOption option, AzulPolicyValueNetwork network, AzulAlphaBeta alphaBeta,
      boolean exactRound) {
    this.option = option;
    this.network = network;
    this.evaluator = network == null ? AzulMcts.uniformEvaluator() : network::predict;
    this.alphaBeta = alphaBeta;
    this.exactRound = exactRound;
  }

  static List<AiModelOption> listModels() {
    List<AiModelOption> models = new ArrayList<>();
    models.add(UNIFORM);
    if (Files.notExists(MODELS_DIRECTORY)) {
      return models;
    }
    try (Stream<Path> entries = Files.list(MODELS_DIRECTORY)) {
      entries.filter(path -> Files.isDirectory(path, NOFOLLOW_LINKS))
          .filter(path -> !UNIFORM.id().equals(path.getFileName().toString()))
          .filter(AiOpponent::hasCheckpoint)
          .map(path -> {
            String id = path.getFileName().toString();
            return new AiModelOption(id, id, hasNnueCheckpoint(path));
          })
          .sorted(Comparator.comparing(AiModelOption::id))
          .forEachOrdered(models::add);
    } catch (IOException | UncheckedIOException exception) {
      throw new IllegalStateException("Could not list Azul AI models", exception);
    }
    return models;
  }

  private static boolean hasCheckpoint(Path modelDirectory) {
    if (hasNnueCheckpoint(modelDirectory)) {
      return true;
    }
    try (Stream<Path> entries = Files.list(modelDirectory)) {
      return entries.anyMatch(path -> Files.isRegularFile(path, NOFOLLOW_LINKS)
          && path.getFileName().toString().matches("azul-policy-value-\\d+\\.params"));
    } catch (IOException | UncheckedIOException exception) {
      return false;
    }
  }

  private static boolean hasNnueCheckpoint(Path directory) {
    return Files.isRegularFile(directory.resolve(AzulNnue.CHECKPOINT), NOFOLLOW_LINKS);
  }

  static AiOpponent load(String id, AzulModel initialModel, boolean exactRound) {
    if (UNIFORM.id().equals(id)) {
      requireRoundSearchSupport(UNIFORM, exactRound);
      return new AiOpponent(UNIFORM, null, null, false);
    }
    AiModelOption option = listModels().stream()
        .filter(model -> model.id().equals(id))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Choose an available Azul AI model"));

    requireRoundSearchSupport(option, exactRound);
    Path directory = MODELS_DIRECTORY.resolve(option.id());
    if (option.supportsRoundSearch()) {
      try {
        AzulNnue nnue = AzulNnue.load(directory);
        AzulSearchDepth depth = exactRound ? AzulSearchDepth.ROUND
            : AzulSearchDepth.fixed(AzulAlphaBeta.DEFAULT_DEPTH);
        return new AiOpponent(option, null, new AzulAlphaBeta(nnue, depth), exactRound);
      } catch (IOException exception) {
        throw new IllegalStateException("Could not load Azul NNUE checkpoint " + id, exception);
      }
    }

    AzulPolicyValueNetwork network = null;
    try {
      network = AzulPolicyValueNetwork.load(directory);
      network.predict(new AzulStateEncoder().encode(initialModel));
      return new AiOpponent(option, network, null, false);
    } catch (IOException | MalformedModelException | RuntimeException | LinkageError exception) {
      if (network != null) {
        network.close();
      }
      throw new IllegalStateException(
          "Could not load AI model " + id + ". Check the checkpoint and DJL PyTorch runtime.",
          exception);
    }
  }

  private static void requireRoundSearchSupport(AiModelOption option, boolean exactRound) {
    if (exactRound && !option.supportsRoundSearch()) {
      throw new IllegalArgumentException("Exact round search requires an NNUE opponent");
    }
  }

  AiModelOption option() {
    return option;
  }

  boolean exactRound() {
    return exactRound;
  }

  AzulAction chooseMove(AzulModel model, int actionNumber) {
    if (alphaBeta != null) {
      return alphaBeta.chooseMove(model);
    }
    return new AzulMcts(evaluator, SIMULATIONS_PER_MOVE, seed + actionNumber)
        .search(model).getAction();
  }

  @Override
  public void close() {
    if (network != null) {
      network.close();
    }
  }
}
