package AI;

import Model.AzulModel;
import Model.Tile;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

public class AzulNnueTest {
  @Rule
  public TemporaryFolder temporaryFolder = new TemporaryFolder();

  private final AzulStateEncoder encoder = new AzulStateEncoder();

  @Test
  public void reactsToDraftsAndUpdatesTheAccumulatorFromItsParent() throws Exception {
    AzulModel game = new AzulModel(2, true, 17L, true);
    game.setManualFactoryContents(Collections.nCopies(5,
        List.of(Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK)));
    AzulNnue network = AzulNnue.initialize(17L);
    AzulNnueFeatures.Position root = AzulNnueFeatures.encode(game, 0);
    AzulNnue.Accumulator parent = network.accumulate(root, null);
    float[] original = parent.hidden().clone();
    float[] estimates = new float[3];
    int[] placements = {0, 4, AzulAction.FLOOR_DESTINATION};
    for (int i = 0; i < placements.length; i++) {
      AzulModel drafted = game.copy();
      new AzulAction(0, Tile.BLUE, placements[i]).apply(drafted);
      AzulNnueFeatures.Position position = AzulNnueFeatures.encode(drafted, 0);
      AzulNnue.Accumulator updated = network.accumulate(position, parent);
      AzulNnue.Accumulator rebuilt = network.accumulate(position, null);
      Assert.assertArrayEquals(rebuilt.hidden(), updated.hidden(), 0.000001f);
      Assert.assertArrayEquals(AzulNnueFeatures.encode(drafted, 1).inputs(),
          position.opposite().inputs(), 0.0f);
      estimates[i] = network.estimate(position, updated);
    }
    Assert.assertTrue(estimates[0] > root.heuristic());
    Assert.assertTrue(estimates[1] < root.heuristic());
    Assert.assertTrue(estimates[2] < estimates[1]);
    Assert.assertArrayEquals(original, parent.hidden(), 0.0f);

    float before = network.estimate(root, parent);
    network.train(root, 1, 0.005f);
    float trained = network.estimate(root, network.accumulate(root, null));
    Assert.assertTrue(trained > before);
    Path directory = temporaryFolder.newFolder().toPath();
    network.save(directory, 1.0f);
    network.save(directory, 1.0f);
    AzulNnue loaded = AzulNnue.load(directory);
    Assert.assertEquals(trained, loaded.estimate(root, loaded.accumulate(root, null)), 0.0f);
  }

  @Test
  public void prunedSearchAgreesWithExhaustiveMinimaxAndLeavesTheGameUntouched() {
    AzulModel game = new AzulModel(2, true, 27L);
    while (encoder.legalActions(game).size() > 16) {
      encoder.legalActions(game).get(0).apply(game);
    }
    float[] before = encoder.encode(game);
    int player = game.getCurrentPlayer();
    int depth = 3;
    AzulNnue network = AzulNnue.initialize(27L);
    AzulAction selected = new AzulAlphaBeta(network, depth).chooseMove(game);
    Assert.assertTrue(encoder.legalActions(game).contains(selected));
    Assert.assertArrayEquals(before, encoder.encode(game), 0.0f);

    float optimum = referenceValue(network, game, player, depth);
    selected.apply(game);
    Assert.assertEquals(optimum, referenceValue(network, game, player, depth - 1), 0.000001f);
  }

  @Test
  public void finalRoundIsEvaluatedAsTerminalOnlyAfterTheLastDraft() {
    AzulModel game = new AzulModel(2, true, 17L, true);
    for (Tile color : List.of(Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE)) {
      game.setManualFactoryContents(Collections.nCopies(5, List.of(color, color, color, color)));
      game.takeFromFactory(0, color, 0);
      Assert.assertNull(AzulNnueFeatures.encode(game, 0).outcome());
      for (int factory = 1; factory < 5; factory++) {
        game.takeFromFactory(factory, color, -1);
      }
      AzulNnueFeatures.Position endOfDraft = AzulNnueFeatures.encode(game, 0);
      game.finishRound(true);
      if (game.isGameOver()) {
        int result = Integer.compare(game.getPlayerBoard(0).getScore(), game.getPlayerBoard(1).getScore());
        Assert.assertEquals(Integer.valueOf(result), endOfDraft.outcome());
      } else {
        Assert.assertNull(endOfDraft.outcome());
      }
    }
    Assert.assertTrue(game.isGameOver());
  }

  private float referenceValue(AzulNnue network, AzulModel model, int player, int depth) {
    AzulNnueFeatures.Position position = AzulNnueFeatures.encode(model, player);
    if (position.outcome() != null) {
      return position.outcome();
    }
    if (depth == 0 || position.roundOver()) {
      return network.estimate(position, network.accumulate(position, null));
    }
    boolean maximizing = model.getCurrentPlayer() == player;
    float value = maximizing ? -1.0f : 1.0f;
    for (AzulAction action : encoder.legalActions(model)) {
      AzulModel child = model.copy();
      action.apply(child);
      float reply = referenceValue(network, child, player, depth - 1);
      value = maximizing ? Math.max(value, reply) : Math.min(value, reply);
    }
    return value;
  }
}
