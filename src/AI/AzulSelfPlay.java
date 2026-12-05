package AI;

import Model.AzulModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Generates completed 2-player self-play games and MCTS policy targets.
 */
public final class AzulSelfPlay {
  private final AzulStateEncoder encoder = new AzulStateEncoder();

  public List<AzulTrainingExample> playGame(
      AzulMcts.Evaluator evaluator, int simulationsPerMove, long seed) {
    AzulModel game = new AzulModel(2, true, seed);
    AzulMcts search = new AzulMcts(evaluator, simulationsPerMove, seed ^ 0x9E3779B97F4A7C15L);
    Random moves = new Random(seed ^ 0xA4093822299F31D0L);
    List<PendingExample> pending = new ArrayList<>();

    while (!game.isGameOver()) {
      if (game.isRoundOver()) {
        game.finishRound();
        continue;
      }
      float[] state = encoder.encode(game);
      int playerToMove = game.getCurrentPlayer();
      AzulMcts.SearchResult result = search.search(game);
      Map<AzulAction, Float> distribution = result.getVisitDistribution();
      float[] policy = new float[AzulAction.ACTION_COUNT];
      boolean[] legalActions = new boolean[AzulAction.ACTION_COUNT];
      for (Map.Entry<AzulAction, Float> entry : distribution.entrySet()) {
        int action = entry.getKey().toIndex();
        policy[action] = entry.getValue();
        legalActions[action] = true;
      }
      pending.add(new PendingExample(state, policy, legalActions, playerToMove));
      sampleAction(distribution, result.getAction(), moves).apply(game);
    }

    int outcome = Integer.compare(game.getPlayerBoard(0).getScore(),
        game.getPlayerBoard(1).getScore());
    List<AzulTrainingExample> examples = new ArrayList<>(pending.size());
    for (PendingExample example : pending) {
      float value = example.playerToMove == 0 ? outcome : -outcome;
      examples.add(new AzulTrainingExample(example.state, example.policy, example.legalActions,
          value));
    }
    return examples;
  }

  private AzulAction sampleAction(
      Map<AzulAction, Float> distribution, AzulAction fallback, Random random) {
    double draw = random.nextDouble();
    for (Map.Entry<AzulAction, Float> entry : distribution.entrySet()) {
      draw -= entry.getValue();
      if (draw < 0.0) {
        return entry.getKey();
      }
    }
    return fallback;
  }

  private record PendingExample(
      float[] state, float[] policy, boolean[] legalActions, int playerToMove) {}
}
