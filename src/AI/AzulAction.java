package AI;

import Model.AzulModel;
import Model.Board;
import Model.Tile;

/**
 * One legal Azul draft and placement decision.
 */
public final class AzulAction {
  public static final int CENTER_SOURCE = 5;
  public static final int FLOOR_DESTINATION = 5;
  public static final int ACTION_COUNT = 6 * 5 * 6;

  private final int source;
  private final Tile tile;
  private final int destination;

  public AzulAction(int source, Tile tile, int destination) {
    if (source < 0 || source > CENTER_SOURCE) {
      throw new IllegalArgumentException("Source must be a factory or the center");
    }
    if (tile == null || tile == Tile.MARKER) {
      throw new IllegalArgumentException("A colored tile must be selected");
    }
    if (destination < 0 || destination > FLOOR_DESTINATION) {
      throw new IllegalArgumentException("Destination must be a pattern line or floor");
    }
    this.source = source;
    this.tile = tile;
    this.destination = destination;
  }

  public int getSource() {
    return source;
  }

  public Tile getTile() {
    return tile;
  }

  public int getDestination() {
    return destination;
  }

  public int toIndex() {
    return (source * 5 + tile.ordinal()) * 6 + destination;
  }

  public static AzulAction fromIndex(int index) {
    if (index < 0 || index >= ACTION_COUNT) {
      throw new IllegalArgumentException("Action index is out of range");
    }
    int destination = index % 6;
    int sourceAndTile = index / 6;
    int tile = sourceAndTile % 5;
    int source = sourceAndTile / 5;
    return new AzulAction(source, Tile.values()[tile], destination);
  }

  public void apply(AzulModel model) {
    if (source == CENTER_SOURCE) {
      model.takeFromCenter(tile, destination == FLOOR_DESTINATION
          ? Board.FLOOR_LINE : destination);
    } else {
      model.takeFromFactory(source, tile, destination == FLOOR_DESTINATION
          ? Board.FLOOR_LINE : destination);
    }
  }

  @Override
  public boolean equals(Object other) {
    if (!(other instanceof AzulAction)) {
      return false;
    }
    AzulAction action = (AzulAction) other;
    return source == action.source && tile == action.tile && destination == action.destination;
  }

  @Override
  public int hashCode() {
    return (source * 5 + tile.ordinal()) * 6 + destination;
  }
}
