package Model;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Stores a multiset of tiles available in one factory or the center.
 *
 * <p>Counts are grouped by tile color so a draft can take every tile of one
 * selected color at once.</p>
 */
public class Group {
  Map<Tile, Integer> tiles;

  /**
   * Creates a tile group and counts the supplied tiles by color.
   *
   * @param tiles the tiles initially available in the group
   */
  public Group(List<Tile> tiles) {
    this.tiles = new EnumMap<>(Tile.class);
    for (Tile t : tiles) {
      if (this.tiles.containsKey(t)) {
        this.tiles.put(t, this.tiles.get(t)+1);
      }
      else {
        this.tiles.put(t, 1);
      }
    }
  }

  /**
   * Returns a copy of the tile counts in this group.
   *
   * @return a map from each available color to its count
   */
  public Map<Tile, Integer> getTiles() {
    return new EnumMap<>(tiles);
  }

  /**
   * Takes every tile of the selected color and empties this group.
   *
   * <p>The returned counts represent the tiles left over to be moved to the
   * center.</p>
   *
   * @param tile the color to take
   * @return counts of the remaining colors
   * @throws IllegalArgumentException if the selected color is not available
   */
  public Map<Tile, Integer> removeTiles(Tile tile) {
    if (!tiles.containsKey(tile)) {
      throw new IllegalArgumentException("This tile does not exist in the factory");
    }
    if (tiles.get(tile) <= 0) {
      throw new IllegalArgumentException("There must be at least 1 tile to take");
    }
    Map<Tile, Integer> remaining = new EnumMap<>(tiles);
    remaining.remove(tile);
    tiles = new EnumMap<>(Tile.class);
    return remaining;
  }
}
