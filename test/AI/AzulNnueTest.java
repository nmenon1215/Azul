package AI;

import Model.AzulModel;
import Model.Board;
import Model.Tile;

import api.GameRestController;
import api.GameService;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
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

  @Test
  public void paperArchitecturesUpdateTrainAndReload() throws Exception {
    AzulModel game = new AzulModel(2, true, 68L);
    AzulPaperFeatures.Position initial = AzulPaperFeatures.encode(game, 0);
    encoder.legalActions(game).get(0).apply(game);
    AzulPaperFeatures.Position drafted = AzulPaperFeatures.encode(game, 0);
    for (AzulPaperNetwork.Architecture architecture : AzulPaperNetwork.Architecture.values()) {
      AzulPaperNetwork network = AzulPaperNetwork.initialize(architecture, 17L);
      AzulPaperNetwork.Accumulator parent = network.accumulate(initial, null);
      float[] original = parent.hidden().clone();
      AzulPaperNetwork.Accumulator incremental = network.accumulate(drafted, parent);
      Assert.assertArrayEquals(network.accumulate(drafted, null).hidden(), incremental.hidden(), 0.000002f);
      Assert.assertArrayEquals(original, parent.hidden(), 0.0f);

      float before = network.estimate(incremental);
      AzulPaperNetwork.Optimizer optimizer = network.new Optimizer();
      optimizer.addExample(drafted, 1.0f);
      optimizer.step(0.001f);
      float trained = network.estimate(network.accumulate(drafted, null));
      Assert.assertTrue(trained > before);

      Path directory = temporaryFolder.newFolder().toPath();
      AzulNnue.savePaper(directory, network);
      AzulPaperNetwork loaded = AzulNnue.load(directory).paper();
      Assert.assertEquals(trained, loaded.estimate(loaded.accumulate(drafted, null)), 0.0f);
    }
  }

  @Test
  public void paperSearchCrossesRoundWithExpectedSupplyAndDoesNotChangeTheLiveGame() {
    AzulModel game = new AzulModel(2, true, 17L, true);
    game.setManualFactoryContents(Collections.nCopies(5, List.of(Tile.BLUE, Tile.BLUE, Tile.BLUE, Tile.BLUE)));
    for (int factory = 0; factory < 4; factory++) {
      game.takeFromFactory(factory, Tile.BLUE, Board.FLOOR_LINE);
    }
    float[] original = encoder.encode(game);
    int player = game.getCurrentPlayer();
    AzulPaperNetwork network = AzulPaperNetwork.initialize(AzulPaperNetwork.Architecture.COMPACT, 17L);
    AzulAction chosen = AzulAlphaBeta.forPaper(network, 2).chooseMove(game);
    Assert.assertTrue(encoder.legalActions(game).contains(chosen));
    Assert.assertArrayEquals(original, encoder.encode(game), 0.0f);

    AzulModel child = game.copyWithRandomSeed(101L);
    chosen.apply(child);
    AzulRoundRefill.finishRound(child);
    Assert.assertEquals(2, child.getRoundNumber());
    Assert.assertFalse(child.isAwaitingFactorySetup());
    for (Tile color : AzulRoundRefill.COLORS) {
      int count = child.getFactories().stream().mapToInt(factory -> factory.getTiles().getOrDefault(color, 0)).sum();
      Assert.assertEquals(color == Tile.BLUE ? 0 : 5, count);
    }
    AzulModel secondCopy = game.copyWithRandomSeed(102L);
    chosen.apply(secondCopy);
    AzulRoundRefill.finishRound(secondCopy);
    Assert.assertArrayEquals(encoder.encode(child), encoder.encode(secondCopy), 0.0f);

    float optimum = paperReferenceValue(network, game, player, 2);
    Assert.assertEquals(optimum, paperReferenceValue(network, child, player, 1), 0.000002f);
  }

  @Test
  public void paperSelfPlayBenchmarksAndSelectsTheBestRound() throws Exception {
    Path output = temporaryFolder.newFolder().toPath();
    Path references = temporaryFolder.newFolder().toPath();
    Path legacy = references.resolve("nnue");
    AzulNnue.initialize(3L).save(legacy, 1.0f);
    new AzulPaperTrainer().train(output, references, 2, 2, 1, 17L,
        AzulPaperNetwork.Architecture.COMPACT);
    String report = Files.readString(output.resolve("training.log"));
    Assert.assertTrue(report.contains("Starting benchmark vs nnue"));
    Assert.assertTrue(report.contains("Starting benchmark skipped"));
    Assert.assertTrue(report.contains("validation positions"));
    Assert.assertTrue(report.contains("Checkpoint playoff"));
    Assert.assertTrue(report.contains("Round winners tournament"));
    Assert.assertTrue(report.contains("Saved azul-nnue.bin from round"));
    AzulModel game = new AzulModel(2, true, 18L);
    Assert.assertTrue(encoder.legalActions(game).contains(
        new AzulAlphaBeta(AzulNnue.load(output), 1).chooseMove(game)));
    AzulTournament.main(new String[] {"round-robin", "1", "1", "70", "1",
        output.toString(), legacy.toString(), "paper-heuristic"});
  }

  @Test
  public void paperCheckpointAppearsInThePickerAndPlaysThroughTheApi() throws Exception {
    Path directory = Files.createTempDirectory(Path.of("models"), "test-paper-");
    try {
      String name = directory.getFileName().toString();
      AzulNnue.savePaper(directory,
          AzulPaperNetwork.initialize(AzulPaperNetwork.Architecture.COMPACT, 17L));
      GameService service = new GameService();
      Assert.assertTrue(new GameRestController(service).getAiModels().stream()
          .anyMatch(model -> name.equals(model.id())));
      var game = service.startGame(List.of("Alice"), true, false, name);
      Tile tile = game.factories().get(0).tiles().keySet().iterator().next();
      Assert.assertNotNull(service.draftFromFactory(0, tile, 0).lastAiMove());
    } finally {
      Files.deleteIfExists(directory.resolve(AzulNnue.CHECKPOINT));
      Files.delete(directory);
    }
  }

  @Test
  public void paperTerminalValuePrefersPointsThenCompletedRows() {
    Assert.assertEquals(0, new AzulGameResult(0, 0).outcome());
    Assert.assertEquals(1, new AzulGameResult(0, 1).outcome());
    Assert.assertEquals(-1, new AzulGameResult(0, -1).outcome());
    Assert.assertTrue(new AzulGameResult(1, -5).searchValue()
        > new AzulGameResult(0, 1).searchValue());
    Assert.assertTrue(new AzulGameResult(0, 1).searchValue() > 1.0f);
  }

  @Test
  public void exactSearchMatchesExhaustiveMinimaxWhenTheCenterCanRefill() {
    AzulModel game = new AzulModel(2, true, 17L, true);
    List<Tile> blue = Collections.nCopies(4, Tile.BLUE);
    game.setManualFactoryContents(List.of(blue, blue, blue,
        List.of(Tile.BLUE, Tile.BLUE, Tile.BLUE, Tile.RED),
        List.of(Tile.RED, Tile.RED, Tile.BLACK, Tile.BLACK)));
    for (int factory = 0; factory < 4; factory++) {
      game.takeFromFactory(factory, Tile.BLUE, Board.FLOOR_LINE);
    }
    AzulModel takeCenterFirst = game.copy();
    takeCenterFirst.takeFromCenter(Tile.RED, 0);
    takeCenterFirst.takeFromFactory(4, Tile.BLACK, 0);
    Assert.assertFalse(takeCenterFirst.isRoundOver());
    AzulModel takeFactoryFirst = game.copy();
    takeFactoryFirst.takeFromFactory(4, Tile.BLACK, 0);
    takeFactoryFirst.takeFromCenter(Tile.RED, 0);
    Assert.assertTrue(takeFactoryFirst.isRoundOver());
    Assert.assertNotEquals(takeCenterFirst.getNextStartingPlayer(), takeFactoryFirst.getNextStartingPlayer());

    AzulNnue legacy = AzulNnue.initialize(17L);
    AzulPaperNetwork paper = AzulPaperNetwork.initialize(AzulPaperNetwork.Architecture.COMPACT, 2L);
    assertExactOptimum(game, new AzulAlphaBeta(legacy, AzulSearchDepth.ROUND),
        (leaf, seat) -> referenceValue(legacy, leaf, seat, 0));
    AzulRoundSearch.RoundEvaluator paperValue = (leaf, seat) -> {
      AzulRoundRefill.finishRound(leaf);
      return paperReferenceValue(paper, leaf, seat, 0);
    };
    float optimum = assertExactOptimum(game, AzulAlphaBeta.forPaper(paper, AzulSearchDepth.ROUND),
        paperValue);
    AzulModel fixedDepthChild = game.copy();
    AzulAlphaBeta.forPaper(paper, 2).chooseMove(game).apply(fixedDepthChild);
    Assert.assertTrue(roundReferenceValue(fixedDepthChild, game.getCurrentPlayer(), paperValue) < optimum);
  }

  @Test
  public void exactSearchHandlesIdenticalFactoriesAndTerminalRounds() {
    AzulModel game = new AzulModel(2, true, 17L, true);
    for (Tile color : List.of(Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK)) {
      game.setManualFactoryContents(Collections.nCopies(5, Collections.nCopies(4, color)));
      game.takeFromFactory(0, color, 0);
      for (int factory = 1; factory < 5; factory++) {
        game.takeFromFactory(factory, color, Board.FLOOR_LINE);
      }
      game.finishRound(true);
    }
    game.setManualFactoryContents(Collections.nCopies(5, Collections.nCopies(4, Tile.ICE)));
    for (int factory = 0; factory < 3; factory++) {
      game.takeFromFactory(factory, Tile.ICE, Board.FLOOR_LINE);
    }
    AzulPaperNetwork paper = AzulPaperNetwork.initialize(AzulPaperNetwork.Architecture.COMPACT, 17L);
    AzulAlphaBeta search = AzulAlphaBeta.forPaper(paper, AzulSearchDepth.ROUND);
    assertExactOptimum(game, search, (leaf, seat) -> {
      AzulRoundRefill.finishRound(leaf);
      return paperReferenceValue(paper, leaf, seat, 0);
    });
    Assert.assertEquals(3, search.chooseMove(game).getSource());
    game.takeFromFactory(3, Tile.ICE, Board.FLOOR_LINE);
    Assert.assertEquals(new AzulAction(4, Tile.ICE, 0), search.chooseMove(game));
    Assert.assertEquals(new AzulAction(4, Tile.ICE, 0),
        new AzulAlphaBeta(AzulNnue.initialize(17L), AzulSearchDepth.ROUND).chooseMove(game));
  }

  @Test
  public void roundDepthArgumentKeepsNumericAndTournamentOptionsCompatible() throws Exception {
    Assert.assertEquals(AzulSearchDepth.fixed(2), AzulSearchDepth.parse("2"));
    Assert.assertEquals(AzulSearchDepth.ROUND, AzulSearchDepth.parse("round"));
    Assert.assertThrows(IllegalArgumentException.class, () -> AzulSearchDepth.parse("0"));
    Assert.assertThrows(IllegalArgumentException.class, () -> AzulSearchDepth.parse("-1"));
    Assert.assertThrows(IllegalArgumentException.class,
        () -> AzulTournament.main(new String[] {"round:uniform", "uniform"}));
    Path occupied = temporaryFolder.newFolder().toPath();
    Files.createFile(occupied.resolve("existing-file"));
    IOException exception = Assert.assertThrows(IOException.class, () -> AzulTrain.main(new String[] {
        "nnue-paper", occupied.toString(), "1", "2", "round", "17", "compact"
    }));
    Assert.assertTrue(exception.getMessage().contains("Choose a new or empty training directory"));
  }

  private float assertExactOptimum(AzulModel game, AzulAlphaBeta search,
      AzulRoundSearch.RoundEvaluator evaluator) {
    int player = game.getCurrentPlayer();
    float[] original = encoder.encode(game);
    AzulAction chosen = search.chooseMove(game);
    Assert.assertTrue(encoder.legalActions(game).contains(chosen));
    Assert.assertArrayEquals(original, encoder.encode(game), 0.0f);
    AzulModel child = game.copy();
    chosen.apply(child);
    float optimum = roundReferenceValue(game, player, evaluator);
    Assert.assertEquals(optimum, roundReferenceValue(child, player, evaluator), 0.0f);
    return optimum;
  }

  private float roundReferenceValue(AzulModel game, int player, AzulRoundSearch.RoundEvaluator evaluator) {
    if (game.isRoundOver()) {
      return evaluator.evaluate(game, player);
    }
    boolean maximizing = game.getCurrentPlayer() == player;
    float best = maximizing ? Float.NEGATIVE_INFINITY : Float.POSITIVE_INFINITY;
    for (AzulAction action : encoder.legalActions(game)) {
      AzulModel child = game.copy();
      action.apply(child);
      float value = roundReferenceValue(child, player, evaluator);
      best = maximizing ? Math.max(best, value) : Math.min(best, value);
    }
    return best;
  }

  private float paperReferenceValue(AzulPaperNetwork network, AzulModel model, int player, int depth) {
    if (model.isGameOver()) {
      return AzulGameResult.from(model, player).searchValue();
    }
    if (depth == 0) {
      return network.estimate(network.accumulate(AzulPaperFeatures.encode(model, player), null));
    }
    boolean maximizing = model.getCurrentPlayer() == player;
    float value = maximizing ? Float.NEGATIVE_INFINITY : Float.POSITIVE_INFINITY;
    for (AzulAction action : encoder.legalActions(model)) {
      AzulModel child = model.copy();
      action.apply(child);
      if (child.isRoundOver()) {
        AzulRoundRefill.finishRound(child);
      }
      float reply = paperReferenceValue(network, child, player, depth - 1);
      value = maximizing ? Math.max(value, reply) : Math.min(value, reply);
    }
    return value;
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
