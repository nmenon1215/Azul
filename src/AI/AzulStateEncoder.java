package AI;

import Model.AzulModel;
import Model.Board;
import Model.Group;
import Model.PatternLine;
import Model.Tile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Encodes the public, current-player-relative state for a standard 2-player game.
 */
public final class AzulStateEncoder {
  public static final int INPUT_SIZE = 420;
  private static final Tile[] COLORS = {Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE};
  private static final int PLAYER_COUNT = 2;
  private static final int FACTORY_COUNT = 5;
  private static final int WALL_SIZE = 5;

  public float[] encode(AzulModel model) {
    validateModel(model);
    float[] features = new float[INPUT_SIZE];
    int offset = 0;

    for (Group factory : model.getFactories()) {
      Map<Tile, Integer> counts = factory.getTiles();
      offset = encodeCounts(counts, features, offset, 4.0f);
    }
    Map<Tile, Integer> center = model.getCenter();
    offset = encodeCounts(center, features, offset, 20.0f);
    features[offset++] = count(center, Tile.MARKER);
    offset = encodeCounts(model.getBag(), features, offset, 20.0f);
    offset = encodeCounts(model.getBowl(), features, offset, 20.0f);

    int currentPlayer = model.getCurrentPlayer();
    for (int relativePlayer = 0; relativePlayer < PLAYER_COUNT; relativePlayer++) {
      int player = (currentPlayer + relativePlayer) % PLAYER_COUNT;
      offset = encodeBoard(model.getPlayerBoard(player), features, offset);
    }

    features[offset++] = model.getStartingPlayer() == currentPlayer ? 1.0f : 0.0f;
    features[offset++] = model.getNextStartingPlayer() == currentPlayer ? 1.0f : 0.0f;
    features[offset++] = model.getRoundNumber() / 20.0f;
    if (offset != INPUT_SIZE) {
      throw new IllegalStateException("State feature count does not match the encoder size");
    }
    return features;
  }

  public List<AzulAction> legalActions(AzulModel model) {
    return legalActions(model, (1 << FACTORY_COUNT) - 1);
  }

  List<AzulAction> legalActions(AzulModel model, int factoryMask) {
    validateModel(model);
    List<AzulAction> result = new ArrayList<>();
    if (model.isGameOver() || model.isRoundOver()) {
      return result;
    }

    Board currentBoard = model.getPlayerBoard(model.getCurrentPlayer());
    Tile[][] wall = currentBoard.getWall();
    List<PatternLine> lines = new ArrayList<>(WALL_SIZE);
    for (int row = 0; row < WALL_SIZE; row++) {
      lines.add(currentBoard.getPatternLine(row));
    }
    List<Group> factories = model.getFactories();
    for (int source = 0; source <= AzulAction.CENTER_SOURCE; source++) {
      if (source != AzulAction.CENTER_SOURCE && (factoryMask & (1 << source)) == 0) {
        continue;
      }
      Map<Tile, Integer> counts = source == AzulAction.CENTER_SOURCE
          ? model.getCenter() : factories.get(source).getTiles();
      for (Tile tile : COLORS) {
        if (count(counts, tile) == 0) {
          continue;
        }
        for (int destination = 0; destination <= AzulAction.FLOOR_DESTINATION; destination++) {
          if (isLegalDestination(lines, wall, destination, tile)) {
            result.add(new AzulAction(source, tile, destination));
          }
        }
      }
    }
    return result;
  }

  private int encodeBoard(Board board, float[] features, int offset) {
    Tile[][] wall = board.getWall();
    for (int row = 0; row < WALL_SIZE; row++) {
      for (int col = 0; col < WALL_SIZE; col++) {
        Tile tile = wall[row][col];
        int occupiedState = tile == null ? 0 : tile.ordinal() + 1;
        for (int state = 0; state < 6; state++) {
          features[offset++] = state == occupiedState ? 1.0f : 0.0f;
        }
      }
    }

    for (int lineIndex = 0; lineIndex < WALL_SIZE; lineIndex++) {
      PatternLine line = board.getPatternLine(lineIndex);
      features[offset++] = line.getCount() / (float) line.getCAPACITY();
      for (Tile tile : COLORS) {
        features[offset++] = line.getType() == tile ? 1.0f : 0.0f;
      }
    }

    Map<Tile, Integer> floorTiles = board.getFloorTiles();
    int coloredFloorCount = 0;
    for (Tile tile : COLORS) {
      int count = count(floorTiles, tile);
      features[offset++] = count / 7.0f;
      coloredFloorCount += count;
    }
    features[offset++] = (board.getFloorLineCount() - coloredFloorCount) / 7.0f;
    features[offset++] = board.getScore() / 100.0f;
    features[offset++] = -board.getFloorPenalty() / 14.0f;
    return offset;
  }

  private boolean isLegalDestination(List<PatternLine> lines, Tile[][] wall, int destination, Tile tile) {
    if (destination == AzulAction.FLOOR_DESTINATION) {
      return true;
    }
    PatternLine line = lines.get(destination);
    if (line.isFull() || (line.getCount() > 0 && line.getType() != tile)) {
      return false;
    }
    int wallColumn = (destination + tile.getRank()) % WALL_SIZE;
    return wall[destination][wallColumn] == null;
  }

  private int encodeCounts(
      Map<Tile, Integer> counts, float[] features, int offset, float scale) {
    for (Tile tile : COLORS) {
      features[offset++] = count(counts, tile) / scale;
    }
    return offset;
  }

  private void validateModel(AzulModel model) {
    if (model == null || model.getNumPlayers() != PLAYER_COUNT
        || model.getNumFactories() != FACTORY_COUNT || !model.isSimpleBoard()) {
      throw new IllegalArgumentException("The encoder supports standard 2-player Azul only");
    }
  }

  private int count(Map<Tile, Integer> counts, Tile tile) {
    return counts.getOrDefault(tile, 0);
  }

}
