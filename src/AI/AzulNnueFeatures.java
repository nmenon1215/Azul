package AI;

import Model.AzulModel;
import Model.Board;
import Model.Group;
import Model.PatternLine;
import Model.RoundProjection;
import Model.Tile;

import java.util.Map;

/** Features for evaluating a position from one fixed seat during search. */
final class AzulNnueFeatures {
  private static final int COLORS = 5;
  private static final int FACTORY_CAPACITY = 4;
  private static final int ROUND_OVER = 2;
  private static final int TURN = 3;
  private static final int NEXT_STARTER = 4;
  private static final int FACTORY_COUNTS = 6;
  private static final int PLAYER_OFFSET = FACTORY_COUNTS + COLORS * (FACTORY_CAPACITY + 1);
  private static final int BOARD_SIZE = 5;
  private static final int PLAYER_SIZE = 6 + BOARD_SIZE * (BOARD_SIZE + COLORS);
  static final int SIZE = PLAYER_OFFSET + 2 * PLAYER_SIZE;

  static Position encode(AzulModel model, int player) {
    RoundProjection projection = model.getRoundProjection();
    RoundProjection.Player own = projection.players().get(player);
    RoundProjection.Player opponent = projection.players().get(1 - player);
    boolean roundOver = model.isRoundOver();
    boolean finalRound = projection.willEndThisRound();

    float[] inputs = new float[SIZE];
    inputs[0] = projection.minimumRoundsRemaining() / 5.0f;
    inputs[1] = finalRound ? 1.0f : 0.0f;
    inputs[ROUND_OVER] = roundOver ? 1.0f : 0.0f;
    inputs[TURN] = roundOver ? 0.0f : seatSign(model.getCurrentPlayer(), player);
    inputs[NEXT_STARTER] = seatSign(model.getNextStartingPlayer(), player);
    Map<Tile, Integer> center = model.getCenter();
    inputs[5] = center.getOrDefault(Tile.MARKER, 0);

    // The histogram records draft sizes without giving factory slots an ordering.
    for (Group factory : model.getFactories()) {
      for (Map.Entry<Tile, Integer> entry : factory.getTiles().entrySet()) {
        int count = entry.getValue();
        if (count > 0) {
          int index = FACTORY_COUNTS + entry.getKey().getRank() * FACTORY_CAPACITY + count - 1;
          inputs[index] += 1.0f;
        }
      }
    }
    for (Map.Entry<Tile, Integer> entry : center.entrySet()) {
      if (entry.getKey() != Tile.MARKER) {
        inputs[PLAYER_OFFSET - COLORS + entry.getKey().getRank()] = entry.getValue() / 20.0f;
      }
    }

    int ownWallTiles = encodePlayer(model.getPlayerBoard(player), own, inputs, PLAYER_OFFSET);
    int opponentWallTiles = encodePlayer(
        model.getPlayerBoard(1 - player), opponent, inputs, PLAYER_OFFSET + PLAYER_SIZE);
    // Projected scores already include earned bonuses and the floor penalty, with a floor of zero.
    float margin = own.projectedScore() - opponent.projectedScore()
        + 0.30f * (own.floorPenalty() - opponent.floorPenalty())
        - 0.20f * (own.unfinishedPatternTiles() - opponent.unfinishedPatternTiles())
        + 0.50f * (ownWallTiles - opponentWallTiles);
    float heuristic = margin / (12.0f + 4.0f * projection.minimumRoundsRemaining());
    Integer outcome = null;
    if (model.isGameOver() || (roundOver && finalRound)) {
      outcome = Integer.compare(own.projectedScore(), opponent.projectedScore());
    }
    return new Position(inputs, heuristic, roundOver, outcome);
  }

  private static int encodePlayer(
      Board board, RoundProjection.Player projection, float[] inputs, int offset) {
    inputs[offset++] = projection.scoreBeforeFloor() / 50.0f;
    inputs[offset++] = projection.projectedScore() / 50.0f;
    inputs[offset++] = projection.bonusPoints() / 25.0f;
    inputs[offset++] = -projection.floorPenalty() / 14.0f;
    inputs[offset++] = projection.unfinishedPatternTiles() / 10.0f;
    inputs[offset++] = projection.wallRowSpacesRemaining() / 5.0f;
    int wallTiles = 0;
    for (Tile[] row : board.getWall()) {
      for (Tile tile : row) {
        if (tile != null) {
          inputs[offset] = 1.0f;
          wallTiles++;
        }
        offset++;
      }
    }
    for (int row = 0; row < BOARD_SIZE; row++) {
      PatternLine line = board.getPatternLine(row);
      if (line.getCount() > 0) {
        inputs[offset + line.getType().getRank()] = line.getCount() / (float) line.getCAPACITY();
      }
      offset += COLORS;
    }
    return wallTiles;
  }

  private static int seatSign(int seat, int player) {
    return seat == player ? 1 : -1;
  }

  record Position(float[] inputs, float heuristic, boolean roundOver, Integer outcome) {
    Position opposite() {
      float[] swapped = inputs.clone();
      swapped[TURN] = -swapped[TURN];
      swapped[NEXT_STARTER] = -swapped[NEXT_STARTER];
      System.arraycopy(inputs, PLAYER_OFFSET, swapped, PLAYER_OFFSET + PLAYER_SIZE, PLAYER_SIZE);
      System.arraycopy(inputs, PLAYER_OFFSET + PLAYER_SIZE, swapped, PLAYER_OFFSET, PLAYER_SIZE);
      Integer oppositeOutcome = outcome == null ? null : -outcome;
      return new Position(swapped, -heuristic, roundOver, oppositeOutcome);
    }
  }
}
