package Model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Runs a complete Azul game for two to four players.
 *
 * <p>The model owns the shared tile supply, factories, center, turn order, and
 * player boards. Factory count follows the base rules: two factories per
 * player plus one, with up to four tiles per factory.</p>
 */
public class AzulModel implements MutableAzulModel {
  private static final int TILES_PER_COLOR = 20;
  private static final int TILES_PER_FACTORY = 4;
  private static final long RANDOM_MULTIPLIER = 0x5DEECE66DL;
  private static final long RANDOM_ADDEND = 0xBL;
  private static final long RANDOM_MASK = (1L << 48) - 1;

  private final int numPlayers;
  private final int numFactories;
  private final boolean simpleBoard;
  private long randomState;
  private final List<Board> playerBoards;
  private final List<Group> factories;
  private final Map<Tile, Integer> center;
  private final Map<Tile, Integer> bag;
  private final Map<Tile, Integer> bowl;

  private int currentPlayer;
  private int startingPlayer;
  private int nextStartingPlayer;
  private int roundNumber;
  private boolean gameOver;
  private boolean awaitingFactorySetup;

  /**
   * Starts a game with simple boards and a randomly shuffled tile supply.
   *
   * @param numPlayers the number of players, from 2 through 4
   */
  public AzulModel(int numPlayers) {
    this(numPlayers, true);
  }

  /**
   * Starts a game with the requested board type and a randomly shuffled tile
   * supply.
   *
   * @param numPlayers the number of players, from 2 through 4
   * @param simpleBoard whether to use the standard fixed wall pattern
   */
  public AzulModel(int numPlayers, boolean simpleBoard) {
    this(numPlayers, simpleBoard, new Random().nextLong());
  }

  /**
   * Starts a game with a deterministic random seed, useful for reproducible
   * simulations and tests.
   *
   * @param numPlayers the number of players, from 2 through 4
   * @param simpleBoard whether to use the standard fixed wall pattern
   * @param seed the random seed used to shuffle tile draws
   */
  public AzulModel(int numPlayers, boolean simpleBoard, long seed) {
    this(numPlayers, simpleBoard, seed, false);
  }

  /**
   * Starts a game with optional manual setup before the first factory draw.
   *
   * @param numPlayers the number of players, from two through four
   * @param simpleBoard whether to use the standard fixed wall pattern
   * @param manualFactorySetup whether to wait for manually selected factory tiles
   */
  public AzulModel(int numPlayers, boolean simpleBoard, boolean manualFactorySetup) {
    this(numPlayers, simpleBoard, new Random().nextLong(), manualFactorySetup);
  }

  /**
   * Starts a game with a deterministic random seed and optional manual factory
   * setup before the first round.
   *
   * @param numPlayers the number of players, from two through four
   * @param simpleBoard whether to use the standard fixed wall pattern
   * @param seed the random seed used to shuffle tile draws
   * @param manualFactorySetup whether to wait for manually selected factory tiles
   */
  public AzulModel(
      int numPlayers, boolean simpleBoard, long seed, boolean manualFactorySetup) {
    if (numPlayers < 2 || numPlayers > 4) {
      throw new IllegalArgumentException("Azul requires between 2 and 4 players");
    }
    this.numPlayers = numPlayers;
    this.numFactories = numPlayers * 2 + 1;
    this.simpleBoard = simpleBoard;
    this.randomState = (seed ^ RANDOM_MULTIPLIER) & RANDOM_MASK;
    this.playerBoards = new ArrayList<>();
    this.factories = new ArrayList<>();
    this.center = emptyTileCounts(true);
    this.bag = emptyTileCounts(false);
    this.bowl = emptyTileCounts(false);
    for (int i = 0; i < numPlayers; i++) {
      playerBoards.add(new Board(simpleBoard));
    }
    for (int i = 0; i < numFactories; i++) {
      factories.add(new Group(Collections.<Tile>emptyList()));
    }
    for (Tile tile : coloredTiles()) {
      bag.put(tile, TILES_PER_COLOR);
    }
    this.currentPlayer = 0;
    this.startingPlayer = 0;
    this.nextStartingPlayer = 0;
    this.roundNumber = 1;
    startRound(!manualFactorySetup);
    this.awaitingFactorySetup = manualFactorySetup;
  }

  private AzulModel(AzulModel source) {
    this.numPlayers = source.numPlayers;
    this.numFactories = source.numFactories;
    this.simpleBoard = source.simpleBoard;
    this.randomState = source.randomState;
    this.playerBoards = new ArrayList<>();
    for (Board board : source.playerBoards) {
      playerBoards.add(board.copy());
    }
    this.factories = new ArrayList<>();
    for (Group factory : source.factories) {
      factories.add(copyGroup(factory));
    }
    this.center = new EnumMap<>(source.center);
    this.bag = new EnumMap<>(source.bag);
    this.bowl = new EnumMap<>(source.bowl);
    this.currentPlayer = source.currentPlayer;
    this.startingPlayer = source.startingPlayer;
    this.nextStartingPlayer = source.nextStartingPlayer;
    this.roundNumber = source.roundNumber;
    this.gameOver = source.gameOver;
    this.awaitingFactorySetup = source.awaitingFactorySetup;
  }

  /**
   * Creates a detached copy of this complete game state.
   *
   * <p>The copy preserves the random draw state as well as visible game state,
   * so continuing either game produces independent but equivalent outcomes.</p>
   *
   * @return a complete, independently mutable game copy
   */
  public AzulModel copy() {
    return new AzulModel(this);
  }

  /**
   * Creates an independent simulation copy with a new factory-draw sequence.
   *
   * @param seed the seed used for future factory draws
   * @return a mutable copy with the same visible game state
   */
  public AzulModel copyWithRandomSeed(long seed) {
    AzulModel copy = new AzulModel(this);
    copy.randomState = (seed ^ RANDOM_MULTIPLIER) & RANDOM_MASK;
    return copy;
  }

  /**
   * Returns detached snapshots of all configured factory slots.
   *
   * @return factory groups in stable index order, including empty groups
   */
  @Override
  public Set<Group> getAllFactories() {
    return Collections.unmodifiableSet(new LinkedHashSet<>(getFactories()));
  }

  /**
   * Returns detached factory snapshots in stable index order.
   *
   * @return the configured factory slots
   */
  @Override
  public List<Group> getFactories() {
    List<Group> snapshots = new ArrayList<>();
    for (Group factory : factories) {
      snapshots.add(copyGroup(factory));
    }
    return Collections.unmodifiableList(snapshots);
  }

  /**
   * Returns the configured number of factory slots.
   *
   * @return twice the player count plus one
   */
  @Override
  public int getNumFactories() {
    return numFactories;
  }

  /**
   * Returns the center's current colored tile and marker counts.
   *
   * @return a detached count map; the marker entry is zero or one
   */
  @Override
  public Map<Tile, Integer> getCenter() {
    return new EnumMap<>(center);
  }

  /**
   * Returns the remaining tiles in the shared bag.
   *
   * @return a detached count map by color
   */
  @Override
  public Map<Tile, Integer> getBag() {
    return new EnumMap<>(bag);
  }

  /**
   * Returns tiles in the discard bowl awaiting a bag refill.
   *
   * @return a detached count map by color
   */
  @Override
  public Map<Tile, Integer> getBowl() {
    return new EnumMap<>(bowl);
  }

  /**
   * Returns the number of players in this game.
   *
   * @return a value from 2 through 4
   */
  @Override
  public int getNumPlayers() {
    return numPlayers;
  }

  /**
   * Returns the player whose turn it is.
   *
   * @return the current player index, starting at zero
   */
  @Override
  public int getCurrentPlayer() {
    return currentPlayer;
  }

  /**
   * Returns the player who started this round.
   *
   * @return the starting player index
   */
  @Override
  public int getStartingPlayer() {
    return startingPlayer;
  }

  /**
   * Returns the player currently set to start the next round.
   *
   * @return the player index, starting at zero
   */
  public int getNextStartingPlayer() {
    return nextStartingPlayer;
  }

  /**
   * Returns the one-based number of the current round.
   *
   * @return the current round number
   */
  @Override
  public int getRoundNumber() {
    return roundNumber;
  }

  /**
   * Checks whether all factories and colored center tiles have been drafted.
   *
   * @return {@code true} when the round is ready to be resolved
   */
  @Override
  public boolean isRoundOver() {
    for (Group factory : factories) {
      if (totalTiles(factory.getTiles()) > 0) {
        return false;
      }
    }
    return totalColoredTiles(center) == 0;
  }

  /**
   * Checks whether the game has ended.
   *
   * @return {@code true} after a player completes a wall row or the tile supply
   *         is exhausted with no legal draft remaining
   */
  @Override
  public boolean isGameOver() {
    return gameOver;
  }

  @Override
  public RoundProjection getRoundProjection() {
    List<RoundProjection.Player> players = playerBoards.stream().map(Board::projectRound).toList();
    int spacesRemaining = players.stream()
        .mapToInt(RoundProjection.Player::wallRowSpacesRemaining)
        .min()
        .orElseThrow();
    boolean willEndThisRound = !gameOver && (spacesRemaining == 0 || willExhaustTileSupply());
    Integer minimumRoundsRemaining = simpleBoard ? spacesRemaining : null;
    if (gameOver || willEndThisRound) {
      minimumRoundsRemaining = 0;
    }
    return new RoundProjection(minimumRoundsRemaining, willEndThisRound, players);
  }

  private boolean willExhaustTileSupply() {
    return availableTilesForRound() == 0 && !awaitingFactorySetup && isRoundOver()
        && playerBoards.stream().allMatch(board -> board.copy().resolveRound().isEmpty());
  }

  /**
   * Indicates whether a round is waiting for manual factory contents.
   *
   * @return {@code true} while the round's factories have not been set
   */
  public boolean isAwaitingFactorySetup() {
    return awaitingFactorySetup;
  }

  /**
   * Returns a detached snapshot of the requested player's board.
   *
   * @param player the player index
   * @return a copy that cannot mutate the live model
   */
  @Override
  public Board getPlayerBoard(int player) {
    checkPlayer(player);
    return playerBoards.get(player).copy();
  }

  /**
   * Indicates which board variant is used by every player.
   *
   * @return {@code true} for fixed-pattern simple boards
   */
  public boolean isSimpleBoard() {
    return simpleBoard;
  }

  /**
   * Drafts every tile of one color from a factory.
   *
   * <p>The other colors in that factory move to the center. All drafted tiles
   * go to the requested pattern line, with any overflow sent to the floor and
   * then the bowl if the floor is full.</p>
   *
   * @param factoryIndex the factory's stable index
   * @param tile the color to draft
   * @param patternLineIndex the pattern line, or {@link Board#FLOOR_LINE}
   * @throws IllegalArgumentException if the factory, color, or destination is
   *                                  invalid
   * @throws IllegalStateException if the game ended or the round is ready to
   *                               resolve
   */
  @Override
  public void takeFromFactory(int factoryIndex, Tile tile, int patternLineIndex) {
    requireDraftingAllowed();
    if (factoryIndex < 0 || factoryIndex >= factories.size()) {
      throw new IllegalArgumentException("Factory index is out of range");
    }
    validateColoredTile(tile);
    Board board = playerBoards.get(currentPlayer);
    validateDestination(board, patternLineIndex, tile);
    Group factory = factories.get(factoryIndex);
    Map<Tile, Integer> tiles = factory.getTiles();
    int count = tiles.getOrDefault(tile, 0);
    if (count < 1) {
      throw new IllegalArgumentException("The selected factory has no tiles of that color");
    }

    Map<Tile, Integer> leftovers = factory.removeTiles(tile);
    addCounts(center, leftovers);
    sendDraftedTiles(board, patternLineIndex, tile, count);
    advanceTurn();
  }

  /**
   * Drafts every tile of one color from the center.
   *
   * <p>If the first-player marker is present, the player takes it as well,
   * becomes the next round's starting player, and puts it on the floor line.</p>
   *
   * @param tile the color to draft
   * @param patternLineIndex the pattern line, or {@link Board#FLOOR_LINE}
   * @throws IllegalArgumentException if the color or destination is invalid
   * @throws IllegalStateException if the game ended or the round is ready to
   *                               resolve
   */
  @Override
  public void takeFromCenter(Tile tile, int patternLineIndex) {
    requireDraftingAllowed();
    validateColoredTile(tile);
    Board board = playerBoards.get(currentPlayer);
    validateDestination(board, patternLineIndex, tile);
    int count = center.getOrDefault(tile, 0);
    if (count < 1) {
      throw new IllegalArgumentException("The center has no tiles of that color");
    }

    center.put(tile, 0);
    if (center.getOrDefault(Tile.MARKER, 0) > 0) {
      center.put(Tile.MARKER, 0);
      nextStartingPlayer = currentPlayer;
      board.addToFloor(Tile.MARKER, 1);
    }
    sendDraftedTiles(board, patternLineIndex, tile, count);
    advanceTurn();
  }

  /**
   * Selects a wall cell for a nonempty pattern line on a complicated board.
   *
   * @param player the player whose board is being configured
   * @param patternLineIndex the pattern line to resolve
   * @param row the target wall row
   * @param col the target wall column
   * @throws IllegalArgumentException if the player, line, or position is
   *                                  invalid
   * @throws IllegalStateException if the game is already over
   */
  @Override
  public void setWallPlacement(int player, int patternLineIndex, int row, int col) {
    if (gameOver) {
      throw new IllegalStateException("The game is over");
    }
    checkPlayer(player);
    playerBoards.get(player).setWallPlacement(patternLineIndex, row, col);
  }

  /**
   * Resolves the current round and prepares the next one unless the game ends.
   *
   * <p>Complete pattern lines are scored, floor penalties are applied, and
   * discarded tiles are added to the bowl. When the bag empties, bowl tiles
   * are returned to it before the next factory refill.</p>
   *
   * @throws IllegalStateException if any factory or colored center tile
   *                               remains
   */
  @Override
  public void finishRound() {
    finishRound(false);
  }

  /**
   * Resolves the current round and optionally waits for manually entered
   * factory contents before play resumes.
   *
   * @param deferFactoryRefill whether to pause before filling the next round
   * @throws IllegalStateException if the game is over, the round still has
   *                               draftable tiles, or factory setup is pending
   */
  @Override
  public void finishRound(boolean deferFactoryRefill) {
    if (gameOver) {
      throw new IllegalStateException("The game is over");
    }
    if (awaitingFactorySetup) {
      throw new IllegalStateException("The next round's factories need to be set up");
    }
    if (!isRoundOver()) {
      throw new IllegalStateException("The round still has draftable tiles");
    }
    for (Board board : playerBoards) {
      addCounts(bowl, board.resolveRound());
    }

    boolean completedRow = false;
    for (Board board : playerBoards) {
      completedRow |= board.hasCompletedRow();
    }
    if (completedRow) {
      gameOver = true;
      return;
    }

    roundNumber++;
    startingPlayer = nextStartingPlayer;
    currentPlayer = startingPlayer;
    startRound(!deferFactoryRefill);
    if (deferFactoryRefill) {
      if (availableTilesForRound() == 0) {
        gameOver = true;
      } else {
        awaitingFactorySetup = true;
      }
      return;
    }
    if (totalFactoryTiles() == 0 && totalColoredTiles(center) == 0) {
      gameOver = true;
    }
  }

  /**
   * Sets all factory contents for a round paused for manual setup.
   *
   * <p>Each factory may contain up to four tiles. The total must fill as many
   * factory spaces as the remaining supply allows. Manually entered colors
   * replace the randomized draw while preserving the total bag count.</p>
   *
   * @param manualFactories one list of tiles for each configured factory
   * @throws IllegalArgumentException if the factory count, capacity, tile
   *                                  colors, or total supply is invalid
   * @throws IllegalStateException if no manual factory setup is pending
   */
  @Override
  public void setManualFactoryContents(List<List<Tile>> manualFactories) {
    if (gameOver) {
      throw new IllegalStateException("The game is over");
    }
    if (!awaitingFactorySetup) {
      throw new IllegalStateException("Manual factory setup is not pending");
    }
    if (manualFactories == null || manualFactories.size() != numFactories) {
      throw new IllegalArgumentException("Factory setup must include every factory");
    }

    Map<Tile, Integer> requestedTiles = emptyTileCounts(false);
    int totalRequested = 0;
    List<Group> preparedFactories = new ArrayList<>();
    for (List<Tile> factoryTiles : manualFactories) {
      if (factoryTiles == null || factoryTiles.size() > TILES_PER_FACTORY) {
        throw new IllegalArgumentException("Each factory can contain at most four tiles");
      }
      for (Tile tile : factoryTiles) {
        validateColoredTile(tile);
        requestedTiles.put(tile, requestedTiles.get(tile) + 1);
        totalRequested++;
      }
      preparedFactories.add(new Group(factoryTiles));
    }

    int expectedTiles = Math.min(numFactories * TILES_PER_FACTORY, availableTilesForRound());
    if (totalRequested != expectedTiles) {
      throw new IllegalArgumentException(
          "Factory setup must contain exactly " + expectedTiles + " tiles");
    }

    int fromBag = Math.min(totalRequested, totalTiles(bag));
    reconcileManualTileDraw(bag, requestedTiles, fromBag);
    int fromBowl = totalRequested - fromBag;
    if (fromBowl > 0) {
      refillBagFromBowlIfEmpty();
      reconcileManualTileDraw(bag, requestedTiles, fromBowl);
    }
    for (int i = 0; i < numFactories; i++) {
      factories.set(i, preparedFactories.get(i));
    }
    awaitingFactorySetup = false;
  }

  private void requireDraftingAllowed() {
    if (gameOver) {
      throw new IllegalStateException("The game is over");
    }
    if (isRoundOver()) {
      throw new IllegalStateException("The round is ready to resolve");
    }
  }

  private void validateDestination(Board board, int lineIndex, Tile tile) {
    if (lineIndex == Board.FLOOR_LINE) {
      return;
    }
    if (lineIndex < 0 || lineIndex >= 5) {
      throw new IllegalArgumentException("Pattern line index must be between 0 and 4 or FLOOR_LINE");
    }
    PatternLine line = board.getPatternLine(lineIndex);
    if (line.isFull()) {
      throw new IllegalArgumentException("The selected pattern line is full");
    }
    if (line.getCount() > 0 && line.getType() != tile) {
      throw new IllegalArgumentException("A pattern line cannot contain different colors");
    }
  }

  private void sendDraftedTiles(Board board, int lineIndex, Tile tile, int count) {
    int overflow;
    if (lineIndex == Board.FLOOR_LINE) {
      overflow = board.addToFloor(tile, count);
    } else {
      overflow = board.placeDraftedTiles(lineIndex, tile, count);
    }
    addToBowl(tile, overflow);
  }

  private void advanceTurn() {
    currentPlayer = (currentPlayer + 1) % numPlayers;
  }

  private void startRound() {
    startRound(true);
  }

  private void startRound(boolean refill) {
    for (Tile tile : coloredTiles()) {
      center.put(tile, 0);
    }
    center.put(Tile.MARKER, 1);
    if (refill) {
      refillFactories();
    } else {
      for (int i = 0; i < numFactories; i++) {
        factories.set(i, new Group(Collections.<Tile>emptyList()));
      }
    }
  }

  private void refillFactories() {
    for (int i = 0; i < numFactories; i++) {
      List<Tile> tiles = new ArrayList<>();
      for (int count = 0; count < TILES_PER_FACTORY; count++) {
        Tile tile = drawTile();
        if (tile == null) {
          break;
        }
        tiles.add(tile);
      }
      factories.set(i, new Group(tiles));
    }
  }

  private Tile drawTile() {
    refillBagFromBowlIfEmpty();
    int total = totalTiles(bag);
    if (total == 0) {
      return null;
    }
    int selected = nextRandomInt(total);
    for (Tile tile : coloredTiles()) {
      int count = bag.getOrDefault(tile, 0);
      if (selected < count) {
        bag.put(tile, count - 1);
        return tile;
      }
      selected -= count;
    }
    throw new IllegalStateException("Bag counts are inconsistent");
  }

  private void refillBagFromBowlIfEmpty() {
    if (totalTiles(bag) == 0 && totalTiles(bowl) > 0) {
      for (Tile tile : coloredTiles()) {
        bag.put(tile, bowl.getOrDefault(tile, 0));
        bowl.put(tile, 0);
      }
    }
  }

  private int availableTilesForRound() {
    return totalTiles(bag) + totalTiles(bowl);
  }

  private void reconcileManualTileDraw(
      Map<Tile, Integer> supply, Map<Tile, Integer> requestedTiles, int totalRequested) {
    int matchedTotal = 0;
    for (Tile tile : coloredTiles()) {
      int available = supply.getOrDefault(tile, 0);
      int requested = requestedTiles.getOrDefault(tile, 0);
      int consumed = Math.min(available, requested);
      supply.put(tile, available - consumed);
      requestedTiles.put(tile, requested - consumed);
      matchedTotal += consumed;
    }
    int tilesToReassign = totalRequested - matchedTotal;
    for (Tile tile : coloredTiles()) {
      if (tilesToReassign == 0) {
        break;
      }
      int available = supply.getOrDefault(tile, 0);
      int consumed = Math.min(available, tilesToReassign);
      supply.put(tile, available - consumed);
      tilesToReassign -= consumed;
    }
    int demandToReassign = totalRequested - matchedTotal;
    for (Tile tile : coloredTiles()) {
      if (demandToReassign == 0) {
        break;
      }
      int requested = requestedTiles.getOrDefault(tile, 0);
      int reassigned = Math.min(requested, demandToReassign);
      requestedTiles.put(tile, requested - reassigned);
      demandToReassign -= reassigned;
    }
    if (tilesToReassign != 0 || demandToReassign != 0) {
      throw new IllegalStateException("The remaining tile supply is inconsistent");
    }
  }

  private void addToBowl(Tile tile, int count) {
    if (tile == Tile.MARKER) {
      return;
    }
    if (count > 0) {
      bowl.put(tile, bowl.getOrDefault(tile, 0) + count);
    }
  }

  private int nextRandomInt(int bound) {
    if (bound <= 0) {
      throw new IllegalArgumentException("Random bound must be positive");
    }
    // Keep java.util.Random's sequence in an explicit field so copies can restore future draws.
    if ((bound & -bound) == bound) {
      return (int) ((bound * (long) nextRandomBits(31)) >> 31);
    }
    int bits;
    int value;
    do {
      bits = nextRandomBits(31);
      value = bits % bound;
    } while (bits - value + (bound - 1) < 0);
    return value;
  }

  private int nextRandomBits(int bits) {
    randomState = (randomState * RANDOM_MULTIPLIER + RANDOM_ADDEND) & RANDOM_MASK;
    return (int) (randomState >>> (48 - bits));
  }

  private int totalFactoryTiles() {
    int total = 0;
    for (Group factory : factories) {
      total += totalTiles(factory.getTiles());
    }
    return total;
  }

  private static int totalColoredTiles(Map<Tile, Integer> tiles) {
    int total = 0;
    for (Tile tile : coloredTiles()) {
      total += tiles.getOrDefault(tile, 0);
    }
    return total;
  }

  private static int totalTiles(Map<Tile, Integer> tiles) {
    return totalColoredTiles(tiles);
  }

  private static void addCounts(Map<Tile, Integer> destination,
                                Map<Tile, Integer> source) {
    for (Tile tile : coloredTiles()) {
      int count = source.getOrDefault(tile, 0);
      if (count > 0) {
        destination.put(tile, destination.getOrDefault(tile, 0) + count);
      }
    }
  }

  private static Map<Tile, Integer> emptyTileCounts(boolean includeMarker) {
    Map<Tile, Integer> result = new EnumMap<>(Tile.class);
    for (Tile tile : coloredTiles()) {
      result.put(tile, 0);
    }
    if (includeMarker) {
      result.put(Tile.MARKER, 0);
    }
    return result;
  }

  private static List<Tile> coloredTiles() {
    List<Tile> result = new ArrayList<>();
    for (Tile tile : Tile.values()) {
      if (tile != Tile.MARKER) {
        result.add(tile);
      }
    }
    return result;
  }

  private static Group copyGroup(Group source) {
    List<Tile> tiles = new ArrayList<>();
    for (Map.Entry<Tile, Integer> entry : source.getTiles().entrySet()) {
      for (int i = 0; i < entry.getValue(); i++) {
        tiles.add(entry.getKey());
      }
    }
    return new Group(tiles);
  }

  private static void validateColoredTile(Tile tile) {
    if (tile == null || tile == Tile.MARKER) {
      throw new IllegalArgumentException("A colored tile must be selected");
    }
  }

  private void checkPlayer(int player) {
    if (player < 0 || player >= numPlayers) {
      throw new IllegalArgumentException("Player index is out of range");
    }
  }
}
