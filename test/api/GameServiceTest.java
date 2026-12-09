package api;

import Model.Board;
import Model.Tile;
import api.GameDtos.FactoryState;
import api.GameDtos.GameStateResponse;

import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class GameServiceTest {
  @Test
  public void aiRepliesAndUndoRestoresThePositionBeforeBothDrafts() {
    GameService service = new GameService();
    GameStateResponse initial = service.startGame(List.of("Alice"), true, false, "uniform");
    Assert.assertEquals("uniform", initial.players().get(1).aiModel());
    Assert.assertNull(initial.lastAiMove());

    draftFromFirstAvailableFactory(service, initial);
    GameStateResponse afterReply = service.getState();
    Assert.assertEquals(0, afterReply.currentPlayerIndex());
    Assert.assertNotNull(afterReply.lastAiMove());
    Assert.assertEquals(initial, service.undo());

    draftFromFirstAvailableFactory(service, initial);
    Assert.assertEquals(afterReply, service.getState());
  }

  @Test
  public void aiOpensTheNextRoundAfterItsFactoriesAreSetUp() {
    GameService service = new GameService();
    GameStateResponse initial = service.startGame(List.of("Alice"), true, true, "uniform");
    List<Tile> mixedFactory = List.of(Tile.BLUE, Tile.BLUE, Tile.RED, Tile.RED);
    service.setManualFactoryContents(Collections.nCopies(initial.numFactories(), mixedFactory));

    // With five mixed factories, the AI takes the marker if Alice drafts from factories first.
    drainRound(service);
    GameStateResponse awaitingSetup = service.finishRound();
    Assert.assertTrue(awaitingSetup.awaitingFactorySetup());
    Assert.assertEquals(1, awaitingSetup.startingPlayerIndex());
    Assert.assertNull(awaitingSetup.lastAiMove());

    GameStateResponse afterOpening =
        service.setManualFactoryContents(fullFactories(awaitingSetup, Tile.YELLOW));
    Assert.assertEquals(0, afterOpening.currentPlayerIndex());
    Assert.assertNotNull(afterOpening.lastAiMove());
    Assert.assertEquals(16, totalFactoryTiles(afterOpening));
    Assert.assertEquals(awaitingSetup, service.undo());
  }

  @Test
  public void finalScoreKeepsTheRowBonusAfterAFloorPenaltyAndTheLastAiDraft() {
    GameService service = new GameService();
    GameStateResponse state = service.startGame(List.of("Alice"), true, true, "uniform");
    for (Tile color : List.of(Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE)) {
      List<List<Tile>> factories = fullFactories(state, color);
      if (color == Tile.ICE) {
        // One mixed factory adds a sixth draft, so the AI gets the last turn.
        factories.set(factories.size() - 1, List.of(Tile.ICE, Tile.ICE, Tile.BLUE, Tile.BLUE));
      }
      service.setManualFactoryContents(factories);
      service.draftFromFactory(0, color, 0);
      drainRound(service);
      if (color != Tile.ICE) {
        state = service.finishRound();
      }
    }

    GameStateResponse finalDraft = service.getState();
    Assert.assertNotNull(finalDraft.lastAiMove());
    Assert.assertTrue(finalDraft.willEndThisRound());
    Assert.assertEquals(2, finalDraft.players().get(0).roundProjection().projectedScore());

    GameStateResponse finished = service.finishRound();
    Assert.assertTrue(finished.gameOver());
    Assert.assertEquals(2, finished.players().get(0).score());
  }

  @Test
  public void undoCanBeRepeatedAcrossSuccessfulDrafts() {
    GameService service = new GameService();
    GameStateResponse initial = service.startGame(List.of("Alice", "Bob"), true);

    draftFromFirstAvailableFactory(service, initial);
    GameStateResponse afterFirstDraft = service.getState();
    draftFromFirstAvailableFactory(service, afterFirstDraft);

    Assert.assertEquals(afterFirstDraft, service.undo());
    Assert.assertEquals(initial, service.undo());
    Assert.assertFalse(service.getState().canUndo());
  }

  @Test
  public void undoingRoundResolutionRestoresTheNextDraws() {
    GameService service = new GameService();
    service.startGame(List.of("Alice", "Bob"), true);
    drainRound(service);
    GameStateResponse roundOver = service.getState();

    GameStateResponse nextRound = service.finishRound();
    Assert.assertEquals(2, nextRound.roundNumber());
    Assert.assertEquals(roundOver, service.undo());

    Assert.assertEquals("redoing resolution after undo preserves draws",
        nextRound, service.finishRound());
  }

  @Test
  public void manualFactorySetupOverridesColorsAndCanBeUndone() {
    GameService service = new GameService();
    GameStateResponse firstSetup = service.startGame(List.of("Alice", "Bob"), true, true);
    Assert.assertTrue(firstSetup.awaitingFactorySetup());
    Assert.assertEquals(0, totalFactoryTiles(firstSetup));
    service.setManualFactoryContents(fullFactories(firstSetup, Tile.BLUE));
    drainRound(service);

    GameStateResponse awaitingSetup = service.finishRound();
    Assert.assertTrue(awaitingSetup.manualFactorySetup());
    Assert.assertTrue(awaitingSetup.awaitingFactorySetup());
    Assert.assertEquals(2, awaitingSetup.roundNumber());

    List<List<Tile>> incompleteFactories = new ArrayList<>();
    for (int i = 0; i < awaitingSetup.numFactories(); i++) {
      incompleteFactories.add(List.of());
    }
    Assert.assertThrows(IllegalArgumentException.class,
        () -> service.setManualFactoryContents(incompleteFactories));
    Assert.assertEquals(awaitingSetup, service.getState());

    Tile selectedColor = colorWithSmallestSupply(awaitingSetup);
    List<List<Tile>> manualFactories = new ArrayList<>();
    for (int i = 0; i < awaitingSetup.numFactories(); i++) {
      manualFactories.add(List.of(selectedColor, selectedColor, selectedColor, selectedColor));
    }
    int supplyBefore = total(awaitingSetup.bag()) + total(awaitingSetup.bowl());

    GameStateResponse configured = service.setManualFactoryContents(manualFactories);
    Assert.assertFalse(configured.awaitingFactorySetup());
    Assert.assertFalse(configured.roundOver());
    Assert.assertEquals(20, totalFactoryTiles(configured));
    for (FactoryState factory : configured.factories()) {
      Assert.assertEquals(4, factory.tiles().getOrDefault(selectedColor, 0).intValue());
    }
    Assert.assertEquals(supplyBefore - 20, total(configured.bag()) + total(configured.bowl()));
    Assert.assertEquals(awaitingSetup, service.undo());
    Assert.assertEquals(1, service.undo().roundNumber());
  }

  @Test
  public void manualFactorySetupPausesBeforeTheFirstRound() {
    GameService service = new GameService();
    GameStateResponse awaitingSetup = service.startGame(List.of("Alice", "Bob"), true, true);

    Assert.assertTrue(awaitingSetup.awaitingFactorySetup());
    Assert.assertEquals(1, awaitingSetup.roundNumber());
    Assert.assertEquals(0, totalFactoryTiles(awaitingSetup));

    GameStateResponse configured =
        service.setManualFactoryContents(fullFactories(awaitingSetup, Tile.RED));
    Assert.assertFalse(configured.awaitingFactorySetup());
    Assert.assertEquals(20, totalFactoryTiles(configured));
    Assert.assertEquals(1, configured.roundNumber());
  }

  @Test
  public void invalidDraftDoesNotCreateAnUndoEntry() {
    GameService service = new GameService();
    GameStateResponse initial = service.startGame(List.of("Alice", "Bob"), true);

    Assert.assertThrows(IllegalArgumentException.class,
        () -> service.draftFromFactory(999, Tile.BLUE, Board.FLOOR_LINE));

    Assert.assertEquals(initial, service.getState());
    Assert.assertThrows(IllegalStateException.class, service::undo);
  }

  private static void drainRound(GameService service) {
    while (!service.getState().roundOver()) {
      GameStateResponse state = service.getState();
      FactoryState factory = state.factories().stream()
          .filter(candidate -> total(candidate.tiles()) > 0)
          .findFirst()
          .orElse(null);
      if (factory != null) {
        service.draftFromFactory(
            factory.index(), firstColor(factory.tiles()), Board.FLOOR_LINE);
      } else {
        service.draftFromCenter(firstColor(state.center()), Board.FLOOR_LINE);
      }
    }
  }

  private static void draftFromFirstAvailableFactory(
      GameService service, GameStateResponse state) {
    FactoryState factory = state.factories().stream()
        .filter(candidate -> total(candidate.tiles()) > 0)
        .findFirst()
        .orElseThrow(() -> new AssertionError("Expected a non-empty factory"));
    service.draftFromFactory(
        factory.index(), firstColor(factory.tiles()), Board.FLOOR_LINE);
  }

  private static Tile firstColor(Map<Tile, Integer> counts) {
    for (Tile tile : List.of(Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE)) {
      if (counts.getOrDefault(tile, 0) > 0) {
        return tile;
      }
    }
    throw new AssertionError("Expected at least one colored tile");
  }

  private static Tile colorWithSmallestSupply(GameStateResponse state) {
    List<Tile> colors = List.of(Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE);
    return colors.stream()
        .min((first, second) -> Integer.compare(
            state.bag().getOrDefault(first, 0) + state.bowl().getOrDefault(first, 0),
            state.bag().getOrDefault(second, 0) + state.bowl().getOrDefault(second, 0)))
        .orElseThrow(() -> new AssertionError("Expected a colored tile"));
  }

  private static List<List<Tile>> fullFactories(GameStateResponse state, Tile color) {
    List<List<Tile>> factories = new ArrayList<>();
    for (int i = 0; i < state.numFactories(); i++) {
      factories.add(List.of(color, color, color, color));
    }
    return factories;
  }

  private static int totalFactoryTiles(GameStateResponse state) {
    return state.factories().stream().mapToInt(factory -> total(factory.tiles())).sum();
  }

  private static int total(Map<Tile, Integer> counts) {
    return counts.values().stream().mapToInt(Integer::intValue).sum();
  }
}
