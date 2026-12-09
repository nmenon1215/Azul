package AI;

import Model.AzulModel;
import Model.Board;
import Model.Tile;

/** Score and completed-row margin from a specified seat in a resolved game. */
record AzulGameResult(int points, int rows) {
  static AzulGameResult from(AzulModel game, int seat) {
    Board own = game.getPlayerBoard(seat);
    Board other = game.getPlayerBoard(1 - seat);
    return new AzulGameResult(own.getScore() - other.getScore(),
        completedRows(own) - completedRows(other));
  }

  int outcome() {
    return Integer.signum(softScore());
  }

  float searchValue() {
    // Preserve 10 * points + rows ordering, with wins and losses outside the NNUE range.
    int score = softScore();
    return Integer.signum(score) + score / 1000.0f;
  }

  private int softScore() {
    return 10 * points + rows;
  }

  private static int completedRows(Board board) {
    int completed = 0;
    for (Tile[] row : board.getWall()) {
      boolean full = true;
      for (Tile tile : row) {
        full &= tile != null;
      }
      if (full) {
        completed++;
      }
    }
    return completed;
  }
}
