package Model;

import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Small dependency-free regression suite for the Azul model.
 */
public final class AzulModelTest {
  private AzulModelTest() {
  }

  public static void main(String[] args) {
    supportsTwoToFourPlayers();
    rejectsUnsupportedPlayerCounts();
    scoresSimpleBoardPlacements();
    awardsEndGameBonusesOnceTheWallCompletesSets();
    enforcesComplicatedBoardUniquenessAndFloorOverflow();
    capsFloorPenaltyAndReturnsOverflowToTheBowl();
    takesTheFirstPlayerMarkerAndRefillsFromTheBowl();
    validatesActionsBeforeMutatingTheState();
    completesSeededGamesWithBothBoardTypes();
    System.out.println("AzulModelTest passed");
  }

  private static void supportsTwoToFourPlayers() {
    for (int players = 2; players <= 4; players++) {
      AzulModel model = new AzulModel(players, true, 17L);
      assertEquals(players, model.getNumPlayers(), "player count");
      assertEquals(players * 2 + 1, model.getNumFactories(), "factory count");
      assertEquals(players * 2 + 1, model.getFactories().size(), "factory slots");
      for (Group factory : model.getFactories()) {
        assertEquals(4, total(factory.getTiles()), "initial tiles per factory");
      }
      assertEquals(100 - (players * 2 + 1) * 4, total(model.getBag()),
          "initial bag count");
    }
  }

  private static void rejectsUnsupportedPlayerCounts() {
    expectThrows(IllegalArgumentException.class, () -> new AzulModel(1));
    expectThrows(IllegalArgumentException.class, () -> new AzulModel(5));
  }

  private static void scoresSimpleBoardPlacements() {
    Board board = new Board(true);
    board.fillPatternLine(0, Tile.BLUE, 1);
    assertEquals(1, board.resolveScore(), "isolated tile score");
    assertEquals(Tile.BLUE, board.getWall()[0][0], "blue's row-zero wall cell");

    board.fillPatternLine(0, Tile.YELLOW, 1);
    assertEquals(2, board.resolveScore(), "adjacent tile score");
    assertEquals(3, board.getScore(), "cumulative score");
    assertTrue(board.calculateBonusPoints() == 0, "incomplete wall has no bonus");
    assertEquals(95, board.calculatePotentialBonusPoints(),
        "empty objectives remain available as AI potential");
  }

  private static void awardsEndGameBonusesOnceTheWallCompletesSets() {
    Board rowBoard = new Board(true);
    for (Tile tile : new Tile[] {
        Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE}) {
      rowBoard.fillPatternLine(0, tile, 1);
      rowBoard.resolveScore();
    }
    assertEquals(2, rowBoard.calculateBonusPoints(), "completed row bonus");

    Board colorBoard = new Board(true);
    for (int line = 0; line < 5; line++) {
      colorBoard.fillPatternLine(line, Tile.BLUE, line + 1);
    }
    colorBoard.resolveScore();
    assertEquals(10, colorBoard.calculateBonusPoints(), "completed color bonus");
  }

  private static void enforcesComplicatedBoardUniquenessAndFloorOverflow() {
    Board board = new Board(false);
    for (int line = 0; line < 5; line++) {
      board.fillPatternLine(line, Tile.BLUE, line + 1);
      board.setWallPlacement(line, line, line);
    }
    board.resolveScore();

    board.fillPatternLine(0, Tile.BLUE, 1);
    board.resolveScore();
    assertEquals(1, board.getFloorLineCount(),
        "unplaceable completed line moves to floor");
    assertEquals(5, countColor(board.getWall(), Tile.BLUE),
        "complicated board keeps one blue per row and column");
    assertEquals(10, board.calculateBonusPoints(),
        "five blues earn the color bonus");
    expectThrows(IllegalArgumentException.class,
        () -> board.setWallPlacement(0, 0, 1));
  }

  private static void capsFloorPenaltyAndReturnsOverflowToTheBowl() {
    Board board = new Board(false);
    board.fillPatternLine(Board.FLOOR_LINE, Tile.RED, 10);
    assertEquals(7, board.getFloorLineCount(), "floor capacity");
    assertEquals(-14, board.getFloorPenalty(), "maximum floor penalty");
    Map<Tile, Integer> discarded = board.resolveRound();
    assertEquals(10, discarded.get(Tile.RED).intValue(), "floor and overflow discards");
    assertEquals(0, board.getScore(), "score cannot fall below zero");
    assertEquals(0, board.getFloorLineCount(), "floor clears after round");
  }

  private static void takesTheFirstPlayerMarkerAndRefillsFromTheBowl() {
    AzulModel model = new AzulModel(2, true, 31L);
    Map<Tile, Integer> firstFactory = model.getFactories().get(0).getTiles();
    Tile factoryColor = firstColorWithTiles(firstFactory);
    model.takeFromFactory(0, factoryColor, Board.FLOOR_LINE);

    Tile centerColor = firstColorWithTiles(model.getCenter());
    int centerColorCount = model.getCenter().get(centerColor);
    model.takeFromCenter(centerColor, Board.FLOOR_LINE);
    assertEquals(centerColorCount + 1,
        model.getPlayerBoard(1).getFloorLineCount(),
        "marker and drafted tiles occupy floor spaces");

    for (int round = 0; round < 6; round++) {
      drainRound(model);
      model.finishRound();
      if (round == 0) {
        assertEquals(1, model.getStartingPlayer(), "marker owner starts next round");
        assertEquals(1, model.getCurrentPlayer(), "next round begins with marker owner");
      }
    }
    assertEquals(7, model.getRoundNumber(), "rounds continue after partial refills");
    assertTrue(!model.isGameOver(), "floor-only play does not complete the game");
    assertTrue(total(model.getBag()) > 0, "bowl tiles refill the empty bag");
  }

  private static void validatesActionsBeforeMutatingTheState() {
    AzulModel model = new AzulModel(2, true, 47L);
    Group before = model.getFactories().get(0);
    Tile color = firstColorWithTiles(before.getTiles());
    expectThrows(IllegalArgumentException.class,
        () -> model.takeFromFactory(0, color, 5));
    assertEquals(total(before.getTiles()),
        total(model.getFactories().get(0).getTiles()),
        "invalid draft leaves factory unchanged");
  }

  private static void completesSeededGamesWithBothBoardTypes() {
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

        assertTrue(model.isGameOver(), "seeded game reaches a terminal state");
        for (int player = 0; player < model.getNumPlayers(); player++) {
          assertUniqueRowsAndColumns(model.getPlayerBoard(player).getWall());
          int score = model.getPlayerBoard(player).getScore();
          assertTrue(score >= 0, "final score is nonnegative");
          assertEquals(score, model.getPotentialScore(player),
              "final potential score does not duplicate bonuses");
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
            assertTrue(wall[row][first] != wall[row][second],
                "wall row contains unique colors");
          }
          if (wall[first][row] != null) {
            assertTrue(wall[first][row] != wall[second][row],
                "wall column contains unique colors");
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

  private static void assertEquals(Object expected, Object actual, String message) {
    if (expected == null ? actual != null : !expected.equals(actual)) {
      throw new AssertionError(message + ": expected " + expected + ", got " + actual);
    }
  }

  private static void assertEquals(int expected, int actual, String message) {
    if (expected != actual) {
      throw new AssertionError(message + ": expected " + expected + ", got " + actual);
    }
  }

  private static void assertTrue(boolean condition, String message) {
    if (!condition) {
      throw new AssertionError(message);
    }
  }

  private static void expectThrows(Class<? extends Throwable> expected,
                                   Runnable action) {
    try {
      action.run();
    } catch (Throwable actual) {
      if (expected.isInstance(actual)) {
        return;
      }
      throw new AssertionError("Expected " + expected.getSimpleName()
          + ", got " + actual, actual);
    }
    throw new AssertionError("Expected " + expected.getSimpleName());
  }
}
