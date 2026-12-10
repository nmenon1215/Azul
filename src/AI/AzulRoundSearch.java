package AI;

import Model.AzulModel;
import Model.Board;
import Model.Group;
import Model.PatternLine;
import Model.Tile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

/** Solves the drafts in one round of a classic two-player game. */
final class AzulRoundSearch {
  private static final int FACTORIES = AzulAction.CENTER_SOURCE;
  private static final int BOARD_BITS = 28;
  private static final Comparator<AzulAction> MOVE_ORDER = Comparator
      .comparingInt(AzulAction::getDestination).thenComparingInt(AzulAction::toIndex);
  private final AzulStateEncoder encoder;
  private final RoundEvaluator evaluator;
  private final int player;
  private final int activeFactories;
  private final int[] factoryKeys = new int[1 << FACTORIES];
  private final int[] distinctFactories = new int[1 << FACTORIES];
  private final Transpositions table;

  AzulRoundSearch(AzulStateEncoder encoder, RoundEvaluator evaluator, AzulModel root) {
    this.encoder = encoder;
    this.evaluator = evaluator;
    checkInterrupted();
    if (encoder.legalActions(root).isEmpty()) {
      throw new IllegalArgumentException("Search requires a live state with legal draft actions");
    }
    player = root.getCurrentPlayer();
    List<Map<Tile, Integer>> groups = root.getFactories().stream().map(Group::getTiles).toList();
    List<Map<Tile, Integer>> classes = new ArrayList<>();
    int[] classByFactory = new int[FACTORIES];
    int active = 0;
    Map<Tile, Integer> center = root.getCenter();
    int maxDrafts = 0;
    for (Tile tile : AzulRoundRefill.COLORS) {
      if (center.get(tile) > 0) {
        maxDrafts++;
      }
    }
    for (int factory = 0; factory < FACTORIES; factory++) {
      Map<Tile, Integer> group = groups.get(factory);
      if (!group.isEmpty()) {
        active |= 1 << factory;
        // One direct draft plus at most one future center draft for each leftover color.
        maxDrafts += group.size();
      }
      int groupClass = classes.indexOf(group);
      if (groupClass < 0) {
        groupClass = classes.size();
        classes.add(group);
      }
      classByFactory[factory] = groupClass;
    }
    activeFactories = active;
    for (int mask = active; mask != 0; mask = (mask - 1) & active) {
      int seen = 0;
      for (int factory = 0; factory < FACTORIES; factory++) {
        if ((mask & (1 << factory)) == 0) {
          continue;
        }
        int groupClass = classByFactory[factory];
        // Each of the five group classes needs three bits to count matching factories.
        factoryKeys[mask] += 1 << (3 * groupClass);
        if ((seen & (1 << groupClass)) == 0) {
          distinctFactories[mask] |= 1 << factory;
          seen |= 1 << groupClass;
        }
      }
    }
    // Cache size limits memory only. A discarded entry can always be recomputed.
    table = new Transpositions(1 << Math.min(20, 4 + 2 * maxDrafts));
  }

  AzulAction chooseMove(AzulModel root) {
    checkInterrupted();
    List<AzulAction> actions = actions(root, activeFactories);
    AzulAction best = actions.get(0);
    if (actions.size() == 1) {
      return best;
    }
    float alpha = Float.NEGATIVE_INFINITY;
    for (AzulAction action : actions) {
      float score = searchAfter(root, action, activeFactories, alpha, Float.POSITIVE_INFINITY);
      if (score > alpha) {
        alpha = score;
        best = action;
      }
    }
    return best;
  }

  private float searchAfter(AzulModel parent, AzulAction action, int factories, float alpha, float beta) {
    AzulModel child = parent.copy();
    action.apply(child);
    return minimax(child, factories & ~(1 << action.getSource()), alpha, beta);
  }

  private float minimax(AzulModel model, int factories, float alpha, float beta) {
    checkInterrupted();
    long center = centerKey(model.getCenter());
    long supply = (center << 17) | ((long) factoryKeys[factories] << 2)
        | (model.getCurrentPlayer() << 1) | model.getNextStartingPlayer();
    // Walls, base scores and bag are fixed for the search. At resolution all discarded colors
    // pool in the bowl. Their totals follow from the root supply and tiles still on display or
    // in pattern lines, so only floor occupancy matters for the scores.
    long boards = (boardKey(model.getPlayerBoard(0)) << BOARD_BITS) | boardKey(model.getPlayerBoard(1));
    int slot = table.slot(supply, boards);
    if (table.supplies[slot] == supply && table.boards[slot] == boards) {
      float cached = table.values[slot];
      byte bound = table.bounds[slot];
      if (bound == Transpositions.EXACT || (bound == Transpositions.LOWER && cached >= beta)
          || (bound == Transpositions.UPPER && cached <= alpha)) {
        return cached;
      }
    }
    if (factories == 0 && (center >>> 1) == 0) {
      float value = evaluator.evaluate(model, player);
      table.store(slot, supply, boards, value, Transpositions.EXACT);
      return value;
    }
    float originalAlpha = alpha;
    float originalBeta = beta;
    boolean maximizing = model.getCurrentPlayer() == player;
    float best = maximizing ? Float.NEGATIVE_INFINITY : Float.POSITIVE_INFINITY;
    for (AzulAction action : actions(model, factories)) {
      float value = searchAfter(model, action, factories, alpha, beta);
      if (maximizing) {
        best = Math.max(best, value);
        alpha = Math.max(alpha, best);
      } else {
        best = Math.min(best, value);
        beta = Math.min(beta, best);
      }
      if (alpha >= beta) {
        break;
      }
    }
    byte bound = best <= originalAlpha ? Transpositions.UPPER
        : best >= originalBeta ? Transpositions.LOWER : Transpositions.EXACT;
    table.store(slot, supply, boards, best, bound);
    return best;
  }

  private List<AzulAction> actions(AzulModel model, int factories) {
    List<AzulAction> actions = encoder.legalActions(model, distinctFactories[factories]);
    actions.sort(MOVE_ORDER);
    return actions;
  }

  private static long centerKey(Map<Tile, Integer> center) {
    long key = 0;
    for (Tile tile : AzulRoundRefill.COLORS) {
      key = (key << 5) | center.get(tile);
    }
    return (key << 1) | center.get(Tile.MARKER);
  }

  private static long boardKey(Board board) {
    long key = board.getFloorLineCount();
    for (int row = 0; row < 5; row++) {
      PatternLine line = board.getPatternLine(row);
      int code = line.getCount() == 0 ? 0 : line.getCount() + line.getType().getRank() * (row + 1);
      key = (key << 5) | code;
    }
    return key;
  }

  private static void checkInterrupted() {
    if (Thread.currentThread().isInterrupted()) {
      throw new CancellationException("Round search was interrupted");
    }
  }

  @FunctionalInterface
  interface RoundEvaluator {
    float evaluate(AzulModel model, int player);
  }

  private static final class Transpositions {
    static final byte EXACT = 1;
    static final byte LOWER = 2;
    static final byte UPPER = 3;
    private final long[] supplies;
    private final long[] boards;
    private final float[] values;
    private final byte[] bounds;

    Transpositions(int capacity) {
      supplies = new long[capacity];
      boards = new long[capacity];
      values = new float[capacity];
      bounds = new byte[capacity];
    }

    int slot(long supply, long board) {
      long hash = (supply * 0x9E3779B97F4A7C15L) ^ board;
      hash = (hash ^ (hash >>> 33)) * 0xFF51AFD7ED558CCDL;
      return (int) (hash ^ (hash >>> 33)) & (values.length - 1);
    }

    void store(int slot, long supply, long board, float value, byte bound) {
      supplies[slot] = supply;
      boards[slot] = board;
      values[slot] = value;
      bounds[slot] = bound;
    }
  }
}
