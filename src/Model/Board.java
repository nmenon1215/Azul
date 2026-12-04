package Model;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Holds one player's wall, pattern lines, floor line, and score.
 *
 * <p>A simple board uses Azul's fixed color layout. A complicated board allows
 * any placement that keeps each color unique in its row and column.</p>
 */
public class Board {
  public static final int FLOOR_LINE = -1;
  private static final int WALL_SIZE = 5;
  private static final int FLOOR_CAPACITY = 7;

  private final boolean simple;
  private final PatternLine[] patternLines;
  private final Tile[][] wall;
  private final List<Tile> floorLine;
  private final Map<Integer, int[]> plannedWallPositions;
  private final Map<Tile, Integer> deferredDiscards;
  private int score;

  /**
   * Creates an empty player board.
   *
   * @param simple whether to use the standard fixed wall pattern
   */
  public Board(boolean simple) {
    this.simple = simple;
    this.score = 0;
    this.wall = new Tile[WALL_SIZE][WALL_SIZE];
    this.floorLine = new ArrayList<>();
    this.plannedWallPositions = new HashMap<>();
    this.deferredDiscards = new EnumMap<>(Tile.class);
    this.patternLines = new PatternLine[WALL_SIZE];
    for (int i = 0; i < WALL_SIZE; i++) {
      patternLines[i] = new PatternLine(i + 1);
    }
  }

  private Board(Board source) {
    this(source.simple);
    this.score = source.score;
    for (int row = 0; row < WALL_SIZE; row++) {
      System.arraycopy(source.wall[row], 0, wall[row], 0, WALL_SIZE);
      PatternLine sourceLine = source.patternLines[row];
      if (sourceLine.getCount() > 0) {
        patternLines[row].add(sourceLine.getType(), sourceLine.getCount());
      }
    }
    floorLine.addAll(source.floorLine);
    for (Map.Entry<Integer, int[]> entry : source.plannedWallPositions.entrySet()) {
      plannedWallPositions.put(entry.getKey(), entry.getValue().clone());
    }
    deferredDiscards.putAll(source.deferredDiscards);
  }

  /**
   * Returns whether this board uses the standard fixed wall pattern.
   *
   * @return {@code true} for a simple board
   */
  public boolean isSimple() {
    return simple;
  }

  /**
   * Returns this player's current score, excluding unawarded end-game bonuses.
   *
   * @return the current score
   */
  public int getScore() {
    return score;
  }

  /**
   * Returns a defensive copy of the wall.
   *
   * @return the wall's 5-by-5 tile grid
   */
  public Tile[][] getWall() {
    Tile[][] copy = new Tile[WALL_SIZE][WALL_SIZE];
    for (int row = 0; row < WALL_SIZE; row++) {
      System.arraycopy(wall[row], 0, copy[row], 0, WALL_SIZE);
    }
    return copy;
  }

  /**
   * Returns a copy of the requested pattern line.
   *
   * @param lineIndex the pattern line index, from 0 through 4
   * @return a detached copy of the selected line
   */
  public PatternLine getPatternLine(int lineIndex) {
    checkLineIndex(lineIndex);
    PatternLine source = patternLines[lineIndex];
    PatternLine copy = new PatternLine(source.getCAPACITY());
    if (source.getCount() > 0) {
      copy.add(source.getType(), source.getCount());
    }
    return copy;
  }

  /**
   * Returns how many tiles, including the first-player marker, are on the
   * floor line.
   *
   * @return the number of occupied floor spaces, from 0 through 7
   */
  public int getFloorLineCount() {
    return floorLine.size();
  }

  /**
   * Returns color counts currently on the floor, excluding the marker.
   *
   * @return a copy of the colored floor-tile counts
   */
  public Map<Tile, Integer> getFloorTiles() {
    Map<Tile, Integer> result = new EnumMap<>(Tile.class);
    for (Tile tile : floorLine) {
      if (tile != Tile.MARKER) {
        result.put(tile, result.getOrDefault(tile, 0) + 1);
      }
    }
    return result;
  }

  /**
   * Returns the penalty that will be applied for the current floor line.
   *
   * @return a non-positive penalty, with a minimum of -14
   */
  public int getFloorPenalty() {
    int[] penalties = {0, -1, -2, -4, -6, -8, -11, -14};
    return penalties[Math.min(floorLine.size(), FLOOR_CAPACITY)];
  }

  /**
   * Calculates the end-game bonuses earned by the current wall.
   *
   * @return 2 points per completed row, 7 per completed column, and 10 per
   *         completed color set
   */
  public int calculateBonusPoints() {
    int bonusPoints = 0;
    Map<Tile, Integer> tileCount = new EnumMap<>(Tile.class);
    for (int row = 0; row < WALL_SIZE; row++) {
      boolean filled = true;
      for (int col = 0; col < WALL_SIZE; col++) {
        Tile tile = wall[row][col];
        if (tile == null) {
          filled = false;
        } else {
          tileCount.put(tile, tileCount.getOrDefault(tile, 0) + 1);
        }
      }
      if (filled) {
        bonusPoints += 2;
      }
    }
    for (int col = 0; col < WALL_SIZE; col++) {
      boolean filled = true;
      for (int row = 0; row < WALL_SIZE; row++) {
        if (wall[row][col] == null) {
          filled = false;
          break;
        }
      }
      if (filled) {
        bonusPoints += 7;
      }
    }
    for (Tile tile : Tile.values()) {
      if (tile != Tile.MARKER && tileCount.getOrDefault(tile, 0) == WALL_SIZE) {
        bonusPoints += 10;
      }
    }
    return bonusPoints;
  }

  /**
   * Calculates an optimistic, wall-based bonus value for AI evaluation.
   *
   * <p>It includes completed bonuses and every incomplete row, column, or
   * color set that the current wall geometry still permits. It does not
   * account for whether enough tiles remain in the shared supply.</p>
   *
   * @return completed bonuses plus achievable future bonuses
   */
  public int calculatePotentialBonusPoints() {
    int points = calculateBonusPoints();
    for (int row = 0; row < WALL_SIZE; row++) {
      if (!isRowComplete(row) && canCompleteRow(row)) {
        points += 2;
      }
    }
    for (int col = 0; col < WALL_SIZE; col++) {
      if (!isColumnComplete(col) && canCompleteColumn(col)) {
        points += 7;
      }
    }
    for (Tile tile : Tile.values()) {
      if (tile != Tile.MARKER && countColor(tile) < WALL_SIZE
          && canCompleteColor(tile, WALL_SIZE - countColor(tile))) {
        points += 10;
      }
    }
    return points;
  }

  /**
   * Adds tiles to the first compatible pattern line, sending overflow to the
   * floor. Use the indexed overload when the player chooses a specific line.
   *
   * @param tile the color being added
   * @param count the number of tiles drafted
   * @throws IllegalArgumentException if the color or count is invalid
   */
  public void fillPatternLine(Tile tile, int count) {
    validateColoredTile(tile);
    if (count < 1) {
      throw new IllegalArgumentException("Tile count must be positive");
    }
    for (int line = 0; line < WALL_SIZE; line++) {
      if (canAcceptColor(line, tile) && !patternLines[line].isFull()) {
        int overflow = placeDraftedTiles(line, tile, count);
        addDiscard(deferredDiscards, tile, overflow);
        return;
      }
    }
    int overflow = addToFloor(tile, count);
    addDiscard(deferredDiscards, tile, overflow);
  }

  /**
   * Adds drafted tiles to a selected pattern line, or directly to the floor
   * when {@link #FLOOR_LINE} is selected.
   *
   * @param lineIndex the pattern line index or {@code FLOOR_LINE}
   * @param tile the drafted color
   * @param count the number of tiles drafted
   * @throws IllegalArgumentException if the selection cannot be placed in the
   *                                  requested pattern line
   */
  public void fillPatternLine(int lineIndex, Tile tile, int count) {
    validateColoredTile(tile);
    if (count < 1) {
      throw new IllegalArgumentException("Tile count must be positive");
    }
    int overflow;
    if (lineIndex == FLOOR_LINE) {
      overflow = addToFloor(tile, count);
    } else {
      overflow = placeDraftedTiles(lineIndex, tile, count);
    }
    addDiscard(deferredDiscards, tile, overflow);
  }

  /**
   * Sets a chosen wall cell for a pattern line on a complicated board.
   *
   * <p>If no placement is chosen, a legal position is selected automatically
   * when the line is resolved.</p>
   *
   * @param lineIndex the pattern line index
   * @param row the target wall row
   * @param col the target wall column
   * @throws IllegalArgumentException if the board is simple or the placement
   *                                  violates wall constraints
   */
  public void setWallPlacement(int lineIndex, int row, int col) {
    checkLineIndex(lineIndex);
    if (simple) {
      throw new IllegalArgumentException("Simple boards use fixed wall positions");
    }
    if (patternLines[lineIndex].getCount() == 0) {
      throw new IllegalArgumentException("The selected pattern line is empty");
    }
    checkWallCoordinates(row, col);
    int[] previous = plannedWallPositions.remove(lineIndex);
    Tile tile = patternLines[lineIndex].getType();
    if (!isLegalWallPosition(tile, row, col, lineIndex)) {
      if (previous != null) {
        plannedWallPositions.put(lineIndex, previous);
      }
      throw new IllegalArgumentException("The selected wall position is occupied or violates color uniqueness");
    }
    plannedWallPositions.put(lineIndex, new int[] {row, col});
  }

  /**
   * Transfers full pattern lines to the wall and returns the points scored.
   *
   * <p>Tiles that do not enter the wall are retained for retrieval through
   * {@link #drainDiscardedTiles()}.</p>
   *
   * @return points scored by the newly placed wall tiles
   */
  public int resolveScore() {
    int previousScore = score;
    resolveCompletedLines(deferredDiscards);
    return score - previousScore;
  }

  /**
   * Returns and clears discarded tiles produced by direct board operations.
   *
   * @return tile counts to transfer to the game's bowl
   */
  public Map<Tile, Integer> drainDiscardedTiles() {
    Map<Tile, Integer> result = new EnumMap<>(deferredDiscards);
    deferredDiscards.clear();
    return result;
  }

  boolean canAcceptColor(int lineIndex, Tile tile) {
    checkLineIndex(lineIndex);
    PatternLine line = patternLines[lineIndex];
    if (line.getCount() > 0 && line.getType() != tile) {
      return false;
    }
    if (simple && wall[lineIndex][simpleWallColumn(lineIndex, tile)] != null) {
      return false;
    }
    return true;
  }

  int placeDraftedTiles(int lineIndex, Tile tile, int count) {
    checkLineIndex(lineIndex);
    if (count < 1) {
      throw new IllegalArgumentException("Tile count must be positive");
    }
    PatternLine line = patternLines[lineIndex];
    if (line.isFull()) {
      throw new IllegalArgumentException("The selected pattern line is full");
    }
    if (line.getCount() > 0 && line.getType() != tile) {
      throw new IllegalArgumentException("A pattern line cannot contain different colors");
    }
    if (!canAcceptColor(lineIndex, tile)) {
      return addToFloor(tile, count);
    }
    int accepted = Math.min(count, line.getCAPACITY() - line.getCount());
    line.add(tile, accepted);
    return addToFloor(tile, count - accepted);
  }

  int addToFloor(Tile tile, int count) {
    if (count < 0) {
      throw new IllegalArgumentException("Tile count cannot be negative");
    }
    int accepted = Math.min(count, FLOOR_CAPACITY - floorLine.size());
    for (int i = 0; i < accepted; i++) {
      floorLine.add(tile);
    }
    return count - accepted;
  }

  Map<Tile, Integer> resolveRound() {
    resolveCompletedLines(deferredDiscards);
    score = Math.max(0, score + getFloorPenalty());
    for (Tile tile : floorLine) {
      if (tile != Tile.MARKER) {
        addDiscard(deferredDiscards, tile, 1);
      }
    }
    floorLine.clear();
    return drainDiscardedTiles();
  }

  void addEndGameBonus() {
    score += calculateBonusPoints();
  }

  boolean hasCompletedRow() {
    for (int row = 0; row < WALL_SIZE; row++) {
      if (isRowComplete(row)) {
        return true;
      }
    }
    return false;
  }

  Board copy() {
    return new Board(this);
  }

  private void resolveCompletedLines(Map<Tile, Integer> discards) {
    for (int lineIndex = 0; lineIndex < WALL_SIZE; lineIndex++) {
      PatternLine line = patternLines[lineIndex];
      if (!line.isFull()) {
        continue;
      }
      Tile tile = line.getType();
      int[] position = plannedWallPositions.get(lineIndex);
      if (simple) {
        position = new int[] {lineIndex, simpleWallColumn(lineIndex, tile)};
      } else if (position == null) {
        position = findLegalWallPosition(tile, lineIndex);
      }

      if (position == null || !isLegalWallPosition(tile, position[0], position[1], lineIndex)) {
        int overflow = addToFloor(tile, line.getCount());
        addDiscard(discards, tile, overflow);
      } else {
        wall[position[0]][position[1]] = tile;
        score += scorePlacement(position[0], position[1]);
        addDiscard(discards, tile, line.getCount() - 1);
      }
      plannedWallPositions.remove(lineIndex);
      line.clear();
    }
  }

  private int[] findLegalWallPosition(Tile tile, int lineIndex) {
    for (int row = 0; row < WALL_SIZE; row++) {
      for (int col = 0; col < WALL_SIZE; col++) {
        if (isLegalWallPosition(tile, row, col, lineIndex)) {
          return new int[] {row, col};
        }
      }
    }
    return null;
  }

  private boolean isLegalWallPosition(Tile tile, int row, int col, int lineIndex) {
    if (row < 0 || row >= WALL_SIZE || col < 0 || col >= WALL_SIZE
        || wall[row][col] != null) {
      return false;
    }
    if (simple && col != simpleWallColumn(row, tile)) {
      return false;
    }
    if (!simple) {
      for (int i = 0; i < WALL_SIZE; i++) {
        if (wall[row][i] == tile || wall[i][col] == tile) {
          return false;
        }
      }
    }
    for (Map.Entry<Integer, int[]> entry : plannedWallPositions.entrySet()) {
      if (entry.getKey() == lineIndex) {
        continue;
      }
      int[] other = entry.getValue();
      if (other[0] == row && other[1] == col) {
        return false;
      }
      if (patternLines[entry.getKey()].getType() == tile
          && (other[0] == row || other[1] == col)) {
        return false;
      }
    }
    return true;
  }

  private int scorePlacement(int row, int col) {
    int horizontal = 1;
    for (int i = col - 1; i >= 0 && wall[row][i] != null; i--) {
      horizontal++;
    }
    for (int i = col + 1; i < WALL_SIZE && wall[row][i] != null; i++) {
      horizontal++;
    }
    int vertical = 1;
    for (int i = row - 1; i >= 0 && wall[i][col] != null; i--) {
      vertical++;
    }
    for (int i = row + 1; i < WALL_SIZE && wall[i][col] != null; i++) {
      vertical++;
    }
    if (horizontal == 1 && vertical == 1) {
      return 1;
    }
    return (horizontal > 1 ? horizontal : 0) + (vertical > 1 ? vertical : 0);
  }

  private boolean canCompleteRow(int row) {
    if (simple) {
      return true;
    }
    boolean[] usedColors = new boolean[WALL_SIZE];
    return completeRowCells(row, 0, usedColors);
  }

  private boolean completeRowCells(int row, int col, boolean[] usedColors) {
    if (col == WALL_SIZE) {
      return true;
    }
    Tile current = wall[row][col];
    if (current != null) {
      int rank = current.getRank();
      if (usedColors[rank]) {
        return false;
      }
      usedColors[rank] = true;
      boolean result = completeRowCells(row, col + 1, usedColors);
      usedColors[rank] = false;
      return result;
    }
    for (Tile tile : coloredTiles()) {
      if (usedColors[tile.getRank()] || isColorInColumn(tile, col)) {
        continue;
      }
      usedColors[tile.getRank()] = true;
      if (completeRowCells(row, col + 1, usedColors)) {
        usedColors[tile.getRank()] = false;
        return true;
      }
      usedColors[tile.getRank()] = false;
    }
    return false;
  }

  private boolean canCompleteColumn(int col) {
    if (simple) {
      return true;
    }
    boolean[] usedColors = new boolean[WALL_SIZE];
    return completeColumnCells(col, 0, usedColors);
  }

  private boolean completeColumnCells(int col, int row, boolean[] usedColors) {
    if (row == WALL_SIZE) {
      return true;
    }
    Tile current = wall[row][col];
    if (current != null) {
      int rank = current.getRank();
      if (usedColors[rank]) {
        return false;
      }
      usedColors[rank] = true;
      boolean result = completeColumnCells(col, row + 1, usedColors);
      usedColors[rank] = false;
      return result;
    }
    for (Tile tile : coloredTiles()) {
      if (usedColors[tile.getRank()] || isColorInRow(tile, row)) {
        continue;
      }
      usedColors[tile.getRank()] = true;
      if (completeColumnCells(col, row + 1, usedColors)) {
        usedColors[tile.getRank()] = false;
        return true;
      }
      usedColors[tile.getRank()] = false;
    }
    return false;
  }

  private boolean canCompleteColor(Tile tile, int needed) {
    if (simple) {
      for (int row = 0; row < WALL_SIZE; row++) {
        int col = simpleWallColumn(row, tile);
        if (wall[row][col] != null && wall[row][col] != tile) {
          return false;
        }
      }
      return true;
    }
    return matchColorCells(tile, 0, needed, new boolean[WALL_SIZE], new boolean[WALL_SIZE]);
  }

  private boolean matchColorCells(Tile tile, int row, int needed,
                                  boolean[] usedRows, boolean[] usedCols) {
    if (needed == 0) {
      return true;
    }
    if (row == WALL_SIZE) {
      return false;
    }
    if (isColorInRow(tile, row)) {
      return matchColorCells(tile, row + 1, needed, usedRows, usedCols);
    }
    for (int col = 0; col < WALL_SIZE; col++) {
      if (usedCols[col] || wall[row][col] != null || isColorInColumn(tile, col)) {
        continue;
      }
      usedRows[row] = true;
      usedCols[col] = true;
      if (matchColorCells(tile, row + 1, needed - 1, usedRows, usedCols)) {
        usedRows[row] = false;
        usedCols[col] = false;
        return true;
      }
      usedRows[row] = false;
      usedCols[col] = false;
    }
    return matchColorCells(tile, row + 1, needed, usedRows, usedCols);
  }

  private boolean isColorInRow(Tile tile, int row) {
    for (int col = 0; col < WALL_SIZE; col++) {
      if (wall[row][col] == tile) {
        return true;
      }
    }
    return false;
  }

  private boolean isColorInColumn(Tile tile, int col) {
    for (int row = 0; row < WALL_SIZE; row++) {
      if (wall[row][col] == tile) {
        return true;
      }
    }
    return false;
  }

  private int countColor(Tile tile) {
    int count = 0;
    for (int row = 0; row < WALL_SIZE; row++) {
      for (int col = 0; col < WALL_SIZE; col++) {
        if (wall[row][col] == tile) {
          count++;
        }
      }
    }
    return count;
  }

  private boolean isRowComplete(int row) {
    for (int col = 0; col < WALL_SIZE; col++) {
      if (wall[row][col] == null) {
        return false;
      }
    }
    return true;
  }

  private boolean isColumnComplete(int col) {
    for (int row = 0; row < WALL_SIZE; row++) {
      if (wall[row][col] == null) {
        return false;
      }
    }
    return true;
  }

  private int simpleWallColumn(int row, Tile tile) {
    return (row + tile.getRank()) % WALL_SIZE;
  }

  private void checkLineIndex(int lineIndex) {
    if (lineIndex < 0 || lineIndex >= WALL_SIZE) {
      throw new IllegalArgumentException("Pattern line index must be between 0 and 4");
    }
  }

  private void checkWallCoordinates(int row, int col) {
    if (row < 0 || row >= WALL_SIZE || col < 0 || col >= WALL_SIZE) {
      throw new IllegalArgumentException("Wall coordinates must be between 0 and 4");
    }
  }

  private static void validateColoredTile(Tile tile) {
    if (tile == null || tile == Tile.MARKER) {
      throw new IllegalArgumentException("A colored tile must be selected");
    }
  }

  private static Tile[] coloredTiles() {
    return new Tile[] {Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE};
  }

  private static void addDiscard(Map<Tile, Integer> discards, Tile tile, int count) {
    if (count > 0) {
      discards.put(tile, discards.getOrDefault(tile, 0) + count);
    }
  }
}
