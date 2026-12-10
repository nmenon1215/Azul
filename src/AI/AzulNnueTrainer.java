package AI;

import Model.AzulModel;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Random;

/** Fits NNUE values to final outcomes and score margins from exploratory alpha-beta self-play. */
final class AzulNnueTrainer {
  private static final float LEARNING_RATE = 0.002f;
  private static final double EXPLORATION = 0.12;
  private static final int EPOCHS = 2;
  private static final int REPLAY_BATCHES = 4;
  private static final float CHECKPOINT_RESIDUAL_WEIGHT = 0.25f;
  private final AzulStateEncoder encoder = new AzulStateEncoder();

  void train(Path directory, int batches, int gamesPerBatch, AzulSearchDepth depth, long seed)
      throws IOException {
    AzulNnue network = AzulNnue.initialize(seed);
    AzulAlphaBeta search = new AzulAlphaBeta(network, depth);
    System.out.printf("NNUE | depth %s | seed %d%n", depth, seed);
    Random gameSeeds = new Random(seed);
    Random shuffle = new Random(seed ^ 0x9E3779B97F4A7C15L);
    Deque<List<Example>> replay = new ArrayDeque<>();
    for (int batch = 0; batch < batches; batch++) {
      List<Example> freshExamples = new ArrayList<>();
      for (int game = 0; game < gamesPerBatch; game++) {
        playGame(search, gameSeeds.nextLong(), freshExamples);
      }
      replay.addLast(freshExamples);
      if (replay.size() > REPLAY_BATCHES) {
        replay.removeFirst();
      }
      List<Example> examples = new ArrayList<>();
      replay.forEach(examples::addAll);
      double squaredError = 0.0;
      for (int epoch = 0; epoch < EPOCHS; epoch++) {
        Collections.shuffle(examples, shuffle);
        for (Example example : examples) {
          squaredError += network.train(example.position(), example.target(), LEARNING_RATE);
        }
      }
      network.save(directory, CHECKPOINT_RESIDUAL_WEIGHT);
      System.out.printf("NNUE batch %d/%d | %d games | %d examples | training MSE %.4f%n",
          batch + 1, batches, gamesPerBatch, examples.size(),
          squaredError / (EPOCHS * (double) examples.size()));
    }
  }

  private void playGame(AzulAlphaBeta search, long seed, List<Example> examples) {
    AzulModel game = new AzulModel(2, true, seed);
    Random exploration = new Random(seed ^ 0xD1B54A32D192ED03L);
    List<AzulNnueFeatures.Position> positions = new ArrayList<>();
    while (!game.isGameOver()) {
      AzulNnueFeatures.Position position = AzulNnueFeatures.encode(game, 0);
      if (position.outcome() == null) {
        positions.add(position);
      }
      if (position.roundOver()) {
        game.finishRound();
      } else {
        chooseMove(game, search, exploration).apply(game);
      }
    }
    int margin = game.getPlayerBoard(0).getScore() - game.getPlayerBoard(1).getScore();
    // Keep the win signal while distinguishing a narrow win from a decisive one.
    float target = 0.5f * (Integer.signum(margin) + (float) Math.tanh(margin / 24.0));
    for (AzulNnueFeatures.Position position : positions) {
      examples.add(new Example(position, target));
      examples.add(new Example(position.opposite(), -target));
    }
  }

  private AzulAction chooseMove(AzulModel game, AzulAlphaBeta search, Random exploration) {
    if (exploration.nextDouble() < EXPLORATION) {
      List<AzulAction> actions = encoder.legalActions(game);
      return actions.get(exploration.nextInt(actions.size()));
    }
    return search.chooseMove(game);
  }

  private record Example(AzulNnueFeatures.Position position, float target) {}
}
