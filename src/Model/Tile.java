package Model;

/**
 * The tile colors used in Azul and the special first-player marker.
 *
 * <p>Each colored tile has a rank used to map pattern lines to wall positions.
 * The marker is not a tile color and has rank {@code -1}.</p>
 */
public enum Tile {
  /** Blue wall tile. */
  BLUE(0),
  /** Yellow wall tile. */
  YELLOW(1),
  /** Red wall tile. */
  RED(2),
  /** Black wall tile. */
  BLACK(3),
  /** Light-blue ("ice") wall tile. */
  ICE(4),
  /** Special marker taken from the center by the first player to draft there. */
  MARKER(-1);
  private final int rank;

  Tile(int rank) {
    this.rank = rank;
  }

  /**
   * Returns this tile's rank for wall-position mapping.
   *
   * @return the rank, or {@code -1} for the first-player marker
   */
  public int getRank() {
    return rank;
  }
}
