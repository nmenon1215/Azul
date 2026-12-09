package AI;

import Model.AzulModel;
import Model.Tile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Supplies one simulated next-round draw for alpha-beta on a detached position. */
final class AzulRoundRefill {
  static final List<Tile> COLORS = List.of(Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE);
  private static final int FACTORY_CAPACITY = 4;

  private AzulRoundRefill() {}

  static void finishRound(AzulModel game) {
    game.finishRound(true);
    if (game.isGameOver()) {
      return;
    }
    Map<Tile, Integer> bag = game.getBag();
    Map<Tile, Integer> bowl = game.getBowl();
    int capacity = game.getNumFactories() * FACTORY_CAPACITY;
    List<Tile> draw = new ArrayList<>(capacity);
    appendExpectedDraw(bag, capacity, draw);
    appendExpectedDraw(bowl, capacity - draw.size(), draw);

    // The live game's random state is private. Use the same shuffle seed for sibling
    // positions with the same visible supply, regardless of the real game seed.
    long seed = game.getRoundNumber();
    for (Tile color : COLORS) {
      seed = (seed * 31 + bag.get(color)) * 31 + bowl.get(color);
    }
    Collections.shuffle(draw, new Random(seed));
    List<List<Tile>> factories = new ArrayList<>(game.getNumFactories());
    for (int i = 0; i < game.getNumFactories(); i++) {
      int start = Math.min(i * FACTORY_CAPACITY, draw.size());
      factories.add(draw.subList(start, Math.min(start + FACTORY_CAPACITY, draw.size())));
    }
    game.setManualFactoryContents(factories);
  }

  private static void appendExpectedDraw(Map<Tile, Integer> supply, int capacity, List<Tile> draw) {
    int total = supply.values().stream().mapToInt(Integer::intValue).sum();
    int wanted = Math.min(capacity, total);
    if (wanted == 0) {
      return;
    }
    int[] counts = new int[COLORS.size()];
    int[] remainders = new int[COLORS.size()];
    int remaining = wanted;
    for (Tile color : COLORS) {
      int index = color.getRank();
      int frequency = wanted * supply.get(color);
      counts[index] = frequency / total;
      remainders[index] = frequency % total;
      remaining -= counts[index];
    }
    // Largest-remainder rounding minimizes the discrepancy and draws exactly wanted tiles.
    while (remaining-- > 0) {
      int largest = 0;
      for (int i = 1; i < remainders.length; i++) {
        if (remainders[i] > remainders[largest]) {
          largest = i;
        }
      }
      counts[largest]++;
      remainders[largest] = -1;
    }
    for (Tile color : COLORS) {
      draw.addAll(Collections.nCopies(counts[color.getRank()], color));
    }
  }
}
