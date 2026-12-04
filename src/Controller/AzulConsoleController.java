package Controller;

import Model.AzulModel;
import Model.Board;
import Model.Group;
import Model.PatternLine;
import Model.ROAzulModel;
import Model.Tile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Runs a complete simple-board Azul game through an ASCII terminal interface.
 *
 * <p>Players draft by entering a factory or the center, a color code, and a
 * pattern-line number or floor destination.</p>
 */
public final class AzulConsoleController {
  private static final Tile[] COLORS = {
      Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE
  };

  private final BufferedReader input;
  private final Appendable output;
  private AzulController controller;
  private List<String> playerNames;

  /**
   * Creates the terminal controller using caller-provided input and output.
   *
   * @param input source of terminal responses
   * @param output destination for prompts and the board display
   * @throws IllegalArgumentException if either argument is {@code null}
   */
  public AzulConsoleController(Reader input, Appendable output) {
    if (input == null || output == null) {
      throw new IllegalArgumentException("Input and output are required");
    }
    this.input = new BufferedReader(input);
    this.output = output;
  }

  /**
   * Starts a game, collects player names, and accepts turns until the game ends.
   *
   * @throws IOException if terminal input or output fails, or input ends before
   *                     the game is complete
   * @throws IllegalStateException if this controller has already started a game
   */
  public void playGame() throws IOException {
    if (controller != null) {
      throw new IllegalStateException("This console controller has already started a game");
    }
    int playerCount = promptPlayerCount();
    playerNames = new ArrayList<>();
    for (int player = 0; player < playerCount; player++) {
      playerNames.add(readNonEmptyLine("Player " + (player + 1) + " name: "));
    }

    controller = new AzulController(new AzulModel(playerCount, true));
    writeLine("");
    writeLine("Starting Azul with " + playerCount + " players.");
    while (!controller.getModel().isGameOver()) {
      ROAzulModel model = controller.getModel();
      if (model.isRoundOver()) {
        writeLine("Round " + model.getRoundNumber() + " is complete.");
        controller.finishRound();
        if (!model.isGameOver()) {
          writeLine("Starting round " + model.getRoundNumber() + ".");
        }
      } else {
        promptTurn(model);
      }
    }
    printFinalScores(controller.getModel());
  }

  /**
   * Provides a command-line entry point for playing with standard input/output.
   *
   * @param args command-line arguments, currently unused
   * @throws IOException if terminal input or output fails
   */
  public static void main(String[] args) throws IOException {
    AzulConsoleController terminal =
        new AzulConsoleController(new InputStreamReader(System.in), System.out);
    terminal.playGame();
  }

  private int promptPlayerCount() throws IOException {
    while (true) {
      String value = readNonEmptyLine("Number of players (2-4): ");
      try {
        int count = Integer.parseInt(value);
        if (count >= 2 && count <= 4) {
          return count;
        }
      } catch (NumberFormatException ignored) {
        // The prompt below explains the accepted input.
      }
      writeLine("Please enter 2, 3, or 4.");
    }
  }

  private void promptTurn(ROAzulModel model) throws IOException {
    int player = model.getCurrentPlayer();
    writeLine("");
    writeLine("Round " + model.getRoundNumber() + " - "
        + playerNames.get(player) + "'s turn");
    printSharedState(model);
    printBoard(player, model);

    while (true) {
      String source = readNonEmptyLine(
          "Choose source: F for factory, C for center: ").toUpperCase(Locale.ROOT);
      int factoryIndex = -1;
      Map<Tile, Integer> available;
      if ("F".equals(source) || "FACTORY".equals(source)) {
        factoryIndex = promptFactoryIndex(model);
        if (factoryIndex == -1) {
          continue;
        }
        available = model.getFactories().get(factoryIndex).getTiles();
      } else if ("C".equals(source) || "CENTER".equals(source)) {
        available = model.getCenter();
      } else {
        writeLine("Enter F for a factory or C for the center.");
        continue;
      }

      Tile tile = parseColor(readNonEmptyLine(
          "Color (B=blue, Y=yellow, R=red, K=black, I=ice): "));
      if (tile == null) {
        writeLine("Unknown color. Use B, Y, R, K, or I.");
        continue;
      }
      if (available.getOrDefault(tile, 0) == 0) {
        writeLine("That source has no " + colorName(tile) + " tiles.");
        continue;
      }

      int destination = promptDestination();
      try {
        if (factoryIndex >= 0) {
          controller.takeFromFactory(player, factoryIndex, tile, destination);
        } else {
          controller.takeFromCenter(player, tile, destination);
        }
        return;
      } catch (IllegalArgumentException | IllegalStateException exception) {
        writeLine("Invalid move: " + exception.getMessage());
      }
    }
  }

  private int promptFactoryIndex(ROAzulModel model) throws IOException {
    while (true) {
      String value = readNonEmptyLine(
          "Factory number (1-" + model.getNumFactories() + "): ");
      try {
        int index = Integer.parseInt(value) - 1;
        if (index >= 0 && index < model.getNumFactories()) {
          if (totalTiles(model.getFactories().get(index).getTiles()) == 0) {
            writeLine("That factory is empty.");
            return -1;
          }
          return index;
        }
      } catch (NumberFormatException ignored) {
        // The prompt below explains the accepted input.
      }
      writeLine("Enter a factory number from 1 to " + model.getNumFactories() + ".");
    }
  }

  private int promptDestination() throws IOException {
    while (true) {
      String value = readNonEmptyLine(
          "Pattern line (1-5), or F for floor: ").toUpperCase(Locale.ROOT);
      if ("F".equals(value) || "FLOOR".equals(value)) {
        return Board.FLOOR_LINE;
      }
      try {
        int line = Integer.parseInt(value);
        if (line >= 1 && line <= 5) {
          return line - 1;
        }
      } catch (NumberFormatException ignored) {
        // The prompt below explains the accepted input.
      }
      writeLine("Enter a pattern line from 1 to 5 or F for the floor.");
    }
  }

  private void printSharedState(ROAzulModel model) throws IOException {
    List<Group> factories = model.getFactories();
    for (int index = 0; index < factories.size(); index++) {
      String tiles = formatTiles(factories.get(index).getTiles(), false);
      writeLine("Factory " + (index + 1) + ": "
          + (tiles.isEmpty() ? "empty" : tiles));
    }
    writeLine("Center: " + formatTiles(model.getCenter(), true));
    writeLine("Scores:");
    for (int player = 0; player < model.getNumPlayers(); player++) {
      writeLine("  " + playerNames.get(player) + ": "
          + model.getPlayerBoard(player).getScore());
    }
  }

  private void printBoard(int player, ROAzulModel model) throws IOException {
    Board board = model.getPlayerBoard(player);
    writeLine("Your pattern lines:");
    for (int line = 0; line < 5; line++) {
      PatternLine patternLine = board.getPatternLine(line);
      writeLine("  " + (line + 1) + " (" + patternLine.getCount()
          + "/" + patternLine.getCAPACITY() + "): "
          + colorNameOrEmpty(patternLine.getType()));
    }

    Tile[][] wall = board.getWall();
    writeLine("Your wall:");
    writeLine("    1 2 3 4 5");
    for (int row = 0; row < 5; row++) {
      StringBuilder line = new StringBuilder("  ").append(row + 1).append(" |");
      for (int col = 0; col < 5; col++) {
        line.append(' ').append(colorCode(wall[row][col]));
      }
      writeLine(line.toString());
    }

    Map<Tile, Integer> floorTiles = board.getFloorTiles();
    int markerCount = board.getFloorLineCount() - totalTiles(floorTiles);
    String floor = formatTiles(floorTiles, false);
    if (markerCount > 0) {
      floor += floor.isEmpty() ? "first-player marker" : ", first-player marker";
    }
    if (floor.isEmpty()) {
      floor = "empty";
    }
    writeLine("Floor (" + board.getFloorLineCount() + "/7, penalty "
        + board.getFloorPenalty() + "): " + floor);
    writeLine("Bonus-aware potential score: " + model.getPotentialScore(player));
  }

  private void printFinalScores(ROAzulModel model) throws IOException {
    writeLine("");
    writeLine("Game over. Final scores:");
    int bestScore = Integer.MIN_VALUE;
    for (int player = 0; player < model.getNumPlayers(); player++) {
      int score = model.getPlayerBoard(player).getScore();
      writeLine("  " + playerNames.get(player) + ": " + score);
      bestScore = Math.max(bestScore, score);
    }
    List<String> winners = new ArrayList<>();
    for (int player = 0; player < model.getNumPlayers(); player++) {
      if (model.getPlayerBoard(player).getScore() == bestScore) {
        winners.add(playerNames.get(player));
      }
    }
    writeLine("Winner" + (winners.size() == 1 ? "" : "s") + ": "
        + String.join(", ", winners));
  }

  private String formatTiles(Map<Tile, Integer> counts, boolean includeMarker) {
    List<String> entries = new ArrayList<>();
    for (Tile tile : COLORS) {
      int count = counts.getOrDefault(tile, 0);
      if (count > 0) {
        entries.add(colorName(tile) + " x" + count);
      }
    }
    if (includeMarker && counts.getOrDefault(Tile.MARKER, 0) > 0) {
      entries.add("first-player marker");
    }
    return String.join(", ", entries);
  }

  private String readNonEmptyLine(String prompt) throws IOException {
    while (true) {
      write(prompt);
      String value = input.readLine();
      if (value == null) {
        throw new IOException("Input ended before the game was complete");
      }
      value = value.trim();
      if (!value.isEmpty()) {
        return value;
      }
      writeLine("Please enter a value.");
    }
  }

  private void writeLine(String value) throws IOException {
    write(value);
    write(System.lineSeparator());
  }

  private void write(String value) throws IOException {
    output.append(value);
  }

  private static Tile parseColor(String value) {
    switch (value.trim().toUpperCase(Locale.ROOT)) {
      case "B":
      case "BLUE":
        return Tile.BLUE;
      case "Y":
      case "YELLOW":
        return Tile.YELLOW;
      case "R":
      case "RED":
        return Tile.RED;
      case "K":
      case "BLACK":
        return Tile.BLACK;
      case "I":
      case "ICE":
        return Tile.ICE;
      default:
        return null;
    }
  }

  private static String colorName(Tile tile) {
    switch (tile) {
      case BLUE:
        return "blue";
      case YELLOW:
        return "yellow";
      case RED:
        return "red";
      case BLACK:
        return "black";
      case ICE:
        return "ice";
      case MARKER:
      default:
        return "marker";
    }
  }

  private static String colorNameOrEmpty(Tile tile) {
    return tile == null ? "empty" : colorName(tile);
  }

  private static char colorCode(Tile tile) {
    if (tile == null) {
      return '-';
    }
    switch (tile) {
      case BLUE:
        return 'B';
      case YELLOW:
        return 'Y';
      case RED:
        return 'R';
      case BLACK:
        return 'K';
      case ICE:
        return 'I';
      case MARKER:
      default:
        return '?';
    }
  }

  private static int totalTiles(Map<Tile, Integer> counts) {
    int total = 0;
    for (Tile tile : COLORS) {
      total += counts.getOrDefault(tile, 0);
    }
    return total;
  }
}
