package Model;

/**
 * Tracks the tiles placed in one of a player's five pattern lines.
 *
 * <p>Each line accepts one color and has a fixed capacity; a full line can be
 * transferred to the matching position on the wall.</p>
 */
public class PatternLine {
  private final int CAPACITY;
  private int count;
  private Tile type;

  /**
   * Creates an empty pattern line with the given capacity.
   *
   * @param capacity the maximum number of tiles this line can hold
   * @throws IllegalArgumentException if the capacity is outside 1 through 5
   */
  public PatternLine(int capacity){
    if (capacity < 1 || capacity > 5) {
      throw new IllegalArgumentException("Pattern Lines have capacity between 1 and 5 inclusive");
    }
    this.CAPACITY = capacity;
    this.count = 0;
    this.type = null;
  }

  /**
   * Returns the maximum number of tiles this line can hold.
   *
   * @return this line's capacity
   */
  public int getCAPACITY() {
    return CAPACITY;
  }

  /**
   * Returns the number of tiles currently in this line.
   *
   * @return the current tile count
   */
  public int getCount() {
    return count;
  }

  /**
   * Returns the color currently assigned to this line, if any.
   *
   * @return the line's tile color, or {@code null} if the line is empty
   */
  public Tile getType() {
    return type;
  }

  /**
   * Checks whether this line has reached its capacity.
   *
   * @return {@code true} if the line is full
   */
  public boolean isFull() {
    return count == CAPACITY;
  }

  /**
   * Adds tiles of one color, up to the line's remaining capacity.
   *
   * @param type the color to add
   * @param count the number of tiles to add
   * @throws IllegalArgumentException if this nonempty line already contains a
   *                                  different color
   */
  public void add(Tile type, int count) {
    if (type == null || type == Tile.MARKER) {
      throw new IllegalArgumentException("A pattern line requires a colored tile");
    }
    if (count < 1) {
      throw new IllegalArgumentException("Tile count must be positive");
    }
    if (this.type != null && this.type != type) {
      throw new IllegalArgumentException("Can't add different kinds of tiles");
    }
    this.type = type;
    this.count = Math.min(this.count + count, CAPACITY);
  }

  /**
   * Empties this line so it can be used again in a later round.
   */
  public void clear() {
    count = 0;
    type = null;
  }
}
