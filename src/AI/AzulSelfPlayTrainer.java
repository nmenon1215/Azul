package AI;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Runs successive self-play generations and trains from an MCTS replay buffer.
 */
public final class AzulSelfPlayTrainer {
  private static final int MAX_REPLAY_EXAMPLES = 50000;

  public void train(
      AzulPolicyValueNetwork network,
      int batches,
      int gamesPerBatch,
      int simulationsPerMove,
      int epochsPerBatch,
      long seed) {
    if (network == null || batches < 1 || gamesPerBatch < 1
        || simulationsPerMove < 1 || epochsPerBatch < 1) {
      throw new IllegalArgumentException("Training counts and network must be valid");
    }

    List<AzulTrainingExample> replay = new ArrayList<>();
    Random trainingRandom = new Random(seed ^ 0x082EFA98EC4E6C89L);
    AzulSelfPlay selfPlay = new AzulSelfPlay();
    boolean networkHasTrained = false;
    for (int batch = 0; batch < batches; batch++) {
      AzulMcts.Evaluator evaluator = networkHasTrained
          ? network::predict : AzulMcts.uniformEvaluator();
      for (int game = 0; game < gamesPerBatch; game++) {
        long gameSeed = seed + (long) batch * gamesPerBatch + game;
        replay.addAll(selfPlay.playGame(evaluator, simulationsPerMove, gameSeed));
        if (replay.size() > MAX_REPLAY_EXAMPLES) {
          replay.subList(0, replay.size() - MAX_REPLAY_EXAMPLES).clear();
        }
      }
      network.train(replay, epochsPerBatch, 0.001f, trainingRandom);
      networkHasTrained = true;
      System.out.println("Completed self-play training batch " + (batch + 1)
          + "/" + batches + " using " + replay.size() + " examples.");
    }
  }
}
