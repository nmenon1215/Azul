package AI;

import Model.AzulModel;
import Model.Board;
import Model.Group;
import Model.PatternLine;
import Model.RoundProjection;
import Model.Tile;

import java.util.Arrays;
import java.util.Map;

/** Sparse, seat-relative encoding for the paper-inspired NNUE checkpoint format. */
final class AzulPaperFeatures {
  private static final int SIDE = 5;
  private static final int WALL_COUNTS = SIDE + 1;
  private static final int FACTORY_CAPACITY = 4;
  private static final int TILE_SUPPLY = 20;
  private static final int FLOOR_COUNTS = 8;
  private static final int GLOBAL_SIZE = 2 * WALL_COUNTS + 5 + SIDE * (FACTORY_CAPACITY + 3);
  private static final int BOARD_SIZE = 5 + FLOOR_COUNTS + SIDE * SIDE
      + SIDE * SIDE * (SIDE + 1) / 2 + 3 * SIDE * WALL_COUNTS;
  static final int SIZE = GLOBAL_SIZE + 2 * BOARD_SIZE;

  private AzulPaperFeatures() {}

  static Position encode(AzulModel game, int seat) {
    RoundProjection projection = game.getRoundProjection();
    Map<Tile, Integer> center = game.getCenter();
    Features features = new Features();
    features.oneHot(WALL_COUNTS, Math.min(SIDE, game.getRoundNumber() - 1));
    features.oneHot(WALL_COUNTS, projection.minimumRoundsRemaining());
    features.put(game.getCurrentPlayer() == seat);
    features.put(game.getNextStartingPlayer() == seat);
    features.put(center.get(Tile.MARKER) > 0);
    features.put(projection.willEndThisRound());
    int projectedMargin = projection.players().get(seat).projectedScore()
        - projection.players().get(1 - seat).projectedScore();
    features.put((float) Math.tanh(projectedMargin / 24.0));

    // Equivalent factories share a histogram, so factory order has no learned meaning.
    int[] factories = new int[SIDE * FACTORY_CAPACITY];
    for (Group factory : game.getFactories()) {
      for (Map.Entry<Tile, Integer> entry : factory.getTiles().entrySet()) {
        int index = entry.getKey().getRank() * FACTORY_CAPACITY + entry.getValue() - 1;
        factories[index]++;
      }
    }
    for (int count : factories) {
      features.put(count / 5.0f);
    }
    encodeSupply(center, features);
    encodeSupply(game.getBag(), features);
    encodeSupply(game.getBowl(), features);
    encodeBoard(game.getPlayerBoard(seat), projection.players().get(seat), features);
    encodeBoard(game.getPlayerBoard(1 - seat), projection.players().get(1 - seat), features);
    return features.build();
  }

  private static void encodeSupply(Map<Tile, Integer> supply, Features features) {
    for (Tile color : AzulRoundRefill.COLORS) {
      features.put(supply.get(color) / (float) TILE_SUPPLY);
    }
  }

  private static void encodeBoard(Board board, RoundProjection.Player projection, Features features) {
    features.put(board.getScore() / 60.0f);
    features.put(projection.projectedScore() / 60.0f);
    features.put(projection.bonusPoints() / 25.0f);
    features.put(-projection.floorPenalty() / 14.0f);
    features.put(projection.unfinishedPatternTiles() / 10.0f);
    features.oneHot(FLOOR_COUNTS, board.getFloorLineCount());

    Tile[][] wall = board.getWall();
    for (Tile[] row : wall) {
      for (Tile tile : row) {
        features.put(tile != null);
      }
    }
    for (int row = 0; row < SIDE; row++) {
      PatternLine line = board.getPatternLine(row);
      int count = line.getCount();
      int color = count == 0 ? -1 : line.getType().getRank();
      features.oneHot((row + 1) * SIDE, count == 0 ? -1 : (count - 1) * SIDE + color);
      if (line.isFull()) {
        wall[row][(row + color) % SIDE] = line.getType();
      }
    }
    int[] columns = new int[SIDE];
    int[] colors = new int[SIDE];
    for (Tile[] row : wall) {
      int occupied = 0;
      for (int column = 0; column < SIDE; column++) {
        if (row[column] != null) {
          occupied++;
          columns[column]++;
          colors[row[column].getRank()]++;
        }
      }
      features.oneHot(WALL_COUNTS, occupied);
    }
    for (int count : columns) {
      features.oneHot(WALL_COUNTS, count);
    }
    for (int count : colors) {
      features.oneHot(WALL_COUNTS, count);
    }
  }

  record Position(int[] indices, float[] values) {}

  private static final class Features {
    private final int[] indices = new int[160];
    private final float[] values = new float[indices.length];
    private int offset;
    private int active;

    void put(boolean value) {
      put(value ? 1.0f : 0.0f);
    }

    void put(float value) {
      if (value != 0.0f) {
        add(offset, value);
      }
      offset++;
    }

    void oneHot(int width, int index) {
      if (index >= 0) {
        add(offset + index, 1.0f);
      }
      offset += width;
    }

    private void add(int index, float value) {
      indices[active] = index;
      values[active++] = value;
    }

    Position build() {
      if (offset != SIZE) {
        throw new IllegalStateException("Paper NNUE feature count does not match its format");
      }
      return new Position(Arrays.copyOf(indices, active), Arrays.copyOf(values, active));
    }
  }
}
