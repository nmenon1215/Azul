package Model;

import java.util.List;

/**
 * Represents the writable Azul model API.
 *
 * <p>This interface extends {@link ROAzulModel} so a mutable model can also be
 * inspected through the read-only view. Its operations cover drafting,
 * complicated-board placement choices, and round resolution.</p>
 */
public interface MutableAzulModel  extends ROAzulModel{

  /**
   * Drafts every tile of one color from a factory and places them in the
   * selected pattern line or on the floor.
   *
   * @param factoryIndex the stable factory index
   * @param tile the color to draft
   * @param patternLineIndex the selected pattern line, or
   *                         {@link Board#FLOOR_LINE} for the floor
   * @throws IllegalArgumentException if the draft or destination is invalid
   * @throws IllegalStateException if the game is over or the round is ready
   *                               to resolve
   */
  void takeFromFactory(int factoryIndex, Tile tile, int patternLineIndex);

  /**
   * Drafts every tile of one color from the center and places them in the
   * selected pattern line or on the floor.
   *
   * <p>If the first-player marker is still in the center, the player also takes
   * it and it occupies a floor-line space.</p>
   *
   * @param tile the color to draft
   * @param patternLineIndex the selected pattern line, or
   *                         {@link Board#FLOOR_LINE} for the floor
   * @throws IllegalArgumentException if the draft or destination is invalid
   * @throws IllegalStateException if the game is over or the round is ready
   *                               to resolve
   */
  void takeFromCenter(Tile tile, int patternLineIndex);

  /**
   * Selects a wall cell for a nonempty pattern line on a complicated board.
   *
   * @param player the player whose board is being configured
   * @param patternLineIndex the pattern line to resolve
   * @param row the target wall row
   * @param col the target wall column
   * @throws IllegalArgumentException if the position is invalid or violates
   *                                  the board's uniqueness rules
   */
  void setWallPlacement(int player, int patternLineIndex, int row, int col);

  /**
   * Applies floor penalties, resolves complete pattern lines, and either ends
   * the game or sets up the next round.
   *
   * @throws IllegalStateException if the current round still has draftable
   *                               tiles
   */
  void finishRound();

  /**
   * Applies floor penalties and pattern-line scoring, optionally pausing
   * before the next round's factory refill.
   *
   * @param deferFactoryRefill whether to wait for manually entered factories
   */
  void finishRound(boolean deferFactoryRefill);

  /**
   * Sets factory contents after a round has been resolved in manual setup mode.
   *
   * @param factories one list of tiles for each configured factory
   */
  void setManualFactoryContents(List<List<Tile>> factories);
}
