package Model;

import org.junit.Assert;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Regression tests for the Azul model.
 */
public class AzulModelTest {
  @Test
  public void supportsTwoToFourPlayers() {
    for (int players = 2; players <= 4; players++) {
      AzulModel model = new AzulModel(players, true, 17L);
      Assert.assertEquals("player count", players, model.getNumPlayers());
      Assert.assertEquals("factory count", players * 2 + 1, model.getNumFactories());
      Assert.assertEquals("factory slots", players * 2 + 1, model.getFactories().size());
      for (Group factory : model.getFactories()) {
        Assert.assertEquals("initial tiles per factory", 4, total(factory.getTiles()));
      }
      Assert.assertEquals("initial bag count",
          100 - (players * 2 + 1) * 4, total(model.getBag()));
    }
  }

  @Test
  public void rejectsUnsupportedPlayerCounts() {
    Assert.assertThrows(IllegalArgumentException.class, () -> new AzulModel(1));
    Assert.assertThrows(IllegalArgumentException.class, () -> new AzulModel(5));
  }

  @Test
  public void scoresSimpleBoardPlacements() {
    Board board = new Board(true);
    board.fillPatternLine(0, Tile.BLUE, 1);
    Assert.assertEquals("isolated tile score", 1, board.resolveScore());
    Assert.assertEquals("blue's row-zero wall cell", Tile.BLUE, board.getWall()[0][0]);

    board.fillPatternLine(0, Tile.YELLOW, 1);
    Assert.assertEquals("adjacent tile score", 2, board.resolveScore());
    Assert.assertEquals("cumulative score", 3, board.getScore());
    Assert.assertEquals("incomplete wall has no bonus", 0, board.calculateBonusPoints());
  }

  @Test
  public void scoresCompletedPatternLinesInWallPlacementOrder() {
    Board board = new Board(true);
    board.fillPatternLine(0, Tile.BLUE, 1);
    board.fillPatternLine(1, Tile.ICE, 2);

    Assert.assertEquals("first tile scores one, then the vertical tile scores two",
        3, board.resolveScore());
    Assert.assertEquals("running score includes both sequential placements", 3, board.getScore());
  }

  @Test
  public void projectsRoundScoreFloorAndCarryoverWithoutChangingTheBoard() {
    Board board = new Board(true);
    board.fillPatternLine(1, Tile.ICE, 2);
    Assert.assertEquals(1, board.projectRound().scoreBeforeFloor());
    board.fillPatternLine(0, Tile.BLUE, 1);
    board.fillPatternLine(2, Tile.YELLOW, 2);
    board.fillPatternLine(Board.FLOOR_LINE, Tile.RED, 1);

    RoundProjection.Player projection = board.projectRound();
    Assert.assertEquals(new RoundProjection.Player(3, 2, 0, -1, 2, 4), projection);
    Assert.assertEquals(0, board.getScore());
    Assert.assertNull(board.getWall()[0][0]);
    Assert.assertTrue(board.getPatternLine(0).isFull());
    Assert.assertEquals(1, board.getFloorLineCount());

    board.resolveRound();
    Assert.assertEquals(projection.projectedScore(), board.getScore());
    Assert.assertEquals(projection.unfinishedPatternTiles(), board.getPatternLine(2).getCount());
  }

  @Test
  public void projectsFinalRoundAsSoonAsAGameEndingPatternLineFills() {
    AzulModel model = new AzulModel(2, true, 17L, true);
    Tile[] colors = {Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE};
    for (int round = 0; round < colors.length; round++) {
      Tile color = colors[round];
      model.setManualFactoryContents(
          Collections.nCopies(model.getNumFactories(), List.of(color, color, color, color)));
      RoundProjection beforeDraft = model.getRoundProjection();
      Assert.assertEquals(Integer.valueOf(5 - round), beforeDraft.minimumRoundsRemaining());
      Assert.assertFalse(beforeDraft.willEndThisRound());

      model.takeFromFactory(0, color, 0);

      RoundProjection projection = model.getRoundProjection();
      boolean lastRound = round == colors.length - 1;
      Assert.assertEquals(Integer.valueOf(4 - round), projection.minimumRoundsRemaining());
      Assert.assertEquals(lastRound, projection.willEndThisRound());
      Assert.assertFalse(model.isRoundOver());
      Assert.assertFalse(model.isGameOver());
      Assert.assertEquals(lastRound ? 2 : 0, projection.players().get(0).bonusPoints());
      Assert.assertEquals(0, projection.players().get(1).scoreBeforeFloor());

      drainRound(model);
      int projectedScore = model.getRoundProjection().players().get(0).projectedScore();
      model.finishRound(true);
      Assert.assertEquals(projectedScore, model.getPlayerBoard(0).getScore());
    }
    Assert.assertTrue(model.isGameOver());
    Assert.assertFalse(model.getRoundProjection().willEndThisRound());
    Assert.assertEquals(Integer.valueOf(0), model.getRoundProjection().minimumRoundsRemaining());
  }

  @Test
  public void openWallProjectionRespondsToPlannedPlacements() {
    AzulModel model = new AzulModel(2, false, 17L);
    Assert.assertNull(model.getRoundProjection().minimumRoundsRemaining());

    Board board = new Board(false);
    Tile[] rowColors = {Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK};
    for (int col = 0; col < rowColors.length; col++) {
      board.fillPatternLine(0, rowColors[col], 1);
      board.setWallPlacement(0, 0, col);
      board.resolveScore();
    }
    board.fillPatternLine(1, Tile.ICE, 2);
    board.setWallPlacement(1, 1, 4);
    Assert.assertEquals(1, board.projectRound().wallRowSpacesRemaining());

    board.setWallPlacement(1, 0, 4);
    Assert.assertEquals(0, board.projectRound().wallRowSpacesRemaining());
    Assert.assertEquals(2, board.projectRound().bonusPoints());
    Assert.assertNull(board.getWall()[0][4]);
  }

  @Test
  public void awardsBonusesAsSoonAsWallSetsComplete() {
    Board rowBoard = new Board(true);
    for (Tile tile : new Tile[] {
        Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE}) {
      rowBoard.fillPatternLine(0, tile, 1);
      rowBoard.resolveScore();
    }
    Assert.assertEquals("completed row bonus", 2, rowBoard.calculateBonusPoints());
    Assert.assertEquals("row bonus is included in the running score", 17, rowBoard.getScore());

    Board colorBoard = new Board(true);
    for (int line = 0; line < 5; line++) {
      colorBoard.fillPatternLine(line, Tile.BLUE, line + 1);
    }
    colorBoard.resolveScore();
    Assert.assertEquals("completed color bonus", 10, colorBoard.calculateBonusPoints());
    Assert.assertEquals("color bonus is included in the running score", 15, colorBoard.getScore());
  }

  @Test
  public void enforcesComplicatedBoardUniquenessAndFloorOverflow() {
    Board board = new Board(false);
    for (int line = 0; line < 5; line++) {
      board.fillPatternLine(line, Tile.BLUE, line + 1);
      board.setWallPlacement(line, line, line);
    }
    board.resolveScore();

    board.fillPatternLine(0, Tile.BLUE, 1);
    board.resolveScore();
    Assert.assertEquals("unplaceable completed line moves to floor",
        1, board.getFloorLineCount());
    Assert.assertEquals("complicated board keeps one blue per row and column",
        5, countColor(board.getWall(), Tile.BLUE));
    Assert.assertEquals("five blues earn the color bonus", 10, board.calculateBonusPoints());
    Assert.assertThrows(IllegalArgumentException.class,
        () -> board.setWallPlacement(0, 0, 1));
  }

  @Test
  public void capsFloorPenaltyAndReturnsOverflowToTheBowl() {
    Board board = new Board(false);
    board.fillPatternLine(Board.FLOOR_LINE, Tile.RED, 10);
    Assert.assertEquals("floor capacity", 7, board.getFloorLineCount());
    Assert.assertEquals("maximum floor penalty", -14, board.getFloorPenalty());
    Map<Tile, Integer> discarded = board.resolveRound();
    Assert.assertEquals("floor and overflow discards", 10, discarded.get(Tile.RED).intValue());
    Assert.assertEquals("score cannot fall below zero", 0, board.getScore());
    Assert.assertEquals("floor clears after round", 0, board.getFloorLineCount());
  }

  @Test
  public void subtractsFloorPenaltyFromTheExistingScore() {
    Board board = new Board(true);
    board.fillPatternLine(0, Tile.BLUE, 1);
    board.fillPatternLine(1, Tile.ICE, 2);
    board.resolveScore();
    board.fillPatternLine(Board.FLOOR_LINE, Tile.RED, 1);

    board.resolveRound();

    Assert.assertEquals("one floor tile subtracts one point", 2, board.getScore());
  }

  @Test
  public void takesTheFirstPlayerMarkerAndRefillsFromTheBowl() {
    AzulModel model = new AzulModel(2, true, 31L);
    Map<Tile, Integer> firstFactory = model.getFactories().get(0).getTiles();
    Tile factoryColor = firstColorWithTiles(firstFactory);
    model.takeFromFactory(0, factoryColor, Board.FLOOR_LINE);

    Tile centerColor = firstColorWithTiles(model.getCenter());
    int centerColorCount = model.getCenter().get(centerColor);
    model.takeFromCenter(centerColor, Board.FLOOR_LINE);
    Assert.assertEquals("marker and drafted tiles occupy floor spaces",
        centerColorCount + 1,
        model.getPlayerBoard(1).getFloorLineCount());

    for (int round = 0; round < 6; round++) {
      drainRound(model);
      model.finishRound();
      if (round == 0) {
        Assert.assertEquals("marker owner starts next round", 1, model.getStartingPlayer());
        Assert.assertEquals("next round begins with marker owner", 1, model.getCurrentPlayer());
      }
    }
    Assert.assertEquals("rounds continue after partial refills", 7, model.getRoundNumber());
    Assert.assertFalse("floor-only play does not complete the game", model.isGameOver());
    Assert.assertTrue("bowl tiles refill the empty bag", total(model.getBag()) > 0);
  }

  @Test
  public void validatesActionsBeforeMutatingTheState() {
    AzulModel model = new AzulModel(2, true, 47L);
    Group before = model.getFactories().get(0);
    Tile color = firstColorWithTiles(before.getTiles());
    Assert.assertThrows(IllegalArgumentException.class,
        () -> model.takeFromFactory(0, color, 5));
    Assert.assertEquals("invalid draft leaves factory unchanged",
        total(before.getTiles()),
        total(model.getFactories().get(0).getTiles()));
  }

  @Test
  public void completesSeededGamesWithBothBoardTypes() {
    for (int players = 2; players <= 4; players++) {
      for (boolean simple : new boolean[] {true, false}) {
        long seed = players * 100L + (simple ? 1 : 2);
        AzulModel model = new AzulModel(players, simple, seed);
        Random random = new Random(seed + 1000L);
        int safety = 0;
        while (!model.isGameOver() && safety++ < 100) {
          while (!model.isRoundOver()) {
            List<Group> factories = model.getFactories();
            int selectedFactory = -1;
            for (int candidate = 0; candidate < factories.size(); candidate++) {
              if (total(factories.get(candidate).getTiles()) > 0) {
                selectedFactory = candidate;
                break;
              }
            }

            Tile tile;
            if (selectedFactory >= 0) {
              tile = randomColor(factories.get(selectedFactory).getTiles(), random);
            } else {
              tile = randomColor(model.getCenter(), random);
            }
            Board board = model.getPlayerBoard(model.getCurrentPlayer());
            int lineIndex = chooseLine(board, tile, random);
            if (selectedFactory >= 0) {
              model.takeFromFactory(selectedFactory, tile, lineIndex);
            } else {
              model.takeFromCenter(tile, lineIndex);
            }
          }
          model.finishRound();
        }

        Assert.assertTrue("seeded game reaches a terminal state", model.isGameOver());
        for (int player = 0; player < model.getNumPlayers(); player++) {
          assertUniqueRowsAndColumns(model.getPlayerBoard(player).getWall());
          int score = model.getPlayerBoard(player).getScore();
          Assert.assertTrue("final score is nonnegative", score >= 0);
        }
      }
    }
  }

  private static int chooseLine(Board board, Tile tile, Random random) {
    int[] candidates = new int[5];
    int count = 0;
    for (int line = 0; line < 5; line++) {
      PatternLine patternLine = board.getPatternLine(line);
      if (!patternLine.isFull()
          && (patternLine.getCount() == 0 || patternLine.getType() == tile)
          && board.canAcceptColor(line, tile)) {
        candidates[count++] = line;
      }
    }
    return count == 0 ? Board.FLOOR_LINE : candidates[random.nextInt(count)];
  }

  private static Tile randomColor(Map<Tile, Integer> counts, Random random) {
    Tile[] colors = {Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE};
    int total = 0;
    for (Tile tile : colors) {
      total += counts.getOrDefault(tile, 0);
    }
    int selected = random.nextInt(total);
    for (Tile tile : colors) {
      int count = counts.getOrDefault(tile, 0);
      if (selected < count) {
        return tile;
      }
      selected -= count;
    }
    throw new AssertionError("Expected a colored tile to draft");
  }

  private static void assertUniqueRowsAndColumns(Tile[][] wall) {
    for (int row = 0; row < 5; row++) {
      for (int first = 0; first < 5; first++) {
        for (int second = first + 1; second < 5; second++) {
          if (wall[row][first] != null) {
            Assert.assertNotEquals("wall row contains unique colors",
                wall[row][first], wall[row][second]);
          }
          if (wall[first][row] != null) {
            Assert.assertNotEquals("wall column contains unique colors",
                wall[first][row], wall[second][row]);
          }
        }
      }
    }
  }

  private static Tile firstColorWithTiles(Map<Tile, Integer> counts) {
    for (Tile tile : new Tile[] {Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE}) {
      if (counts.getOrDefault(tile, 0) > 0) {
        return tile;
      }
    }
    throw new AssertionError("Expected at least one colored tile");
  }

  private static void drainRound(AzulModel model) {
    while (!model.isRoundOver()) {
      List<Group> factories = model.getFactories();
      boolean drafted = false;
      for (int factoryIndex = 0; factoryIndex < factories.size(); factoryIndex++) {
        Map<Tile, Integer> counts = factories.get(factoryIndex).getTiles();
        if (total(counts) > 0) {
          model.takeFromFactory(factoryIndex, firstColorWithTiles(counts),
              Board.FLOOR_LINE);
          drafted = true;
          break;
        }
      }
      if (!drafted) {
        model.takeFromCenter(firstColorWithTiles(model.getCenter()),
            Board.FLOOR_LINE);
      }
    }
  }

  private static int total(Map<Tile, Integer> counts) {
    int total = 0;
    for (Integer count : counts.values()) {
      total += count;
    }
    return total;
  }

  private static int countColor(Tile[][] wall, Tile color) {
    int count = 0;
    for (Tile[] row : wall) {
      for (Tile tile : row) {
        if (tile == color) {
          count++;
        }
      }
    }
    return count;
  }
}
