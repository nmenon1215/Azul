package Controller;

import Model.MutableAzulModel;
import Model.ROAzulModel;
import Model.Tile;

import java.util.List;

/**
 * Coordinates player actions against the Azul model.
 *
 * <p>The controller checks whose turn it is before forwarding drafts, and
 * provides a read-only model view for interfaces and AI clients.</p>
 */
public class AzulController {
  private final MutableAzulModel model;

  /**
   * Creates a controller for an existing mutable game model.
   *
   * @param model the model whose actions this controller coordinates
   * @throws IllegalArgumentException if the model is {@code null}
   */
  public AzulController(MutableAzulModel model) {
    if (model == null) {
      throw new IllegalArgumentException("Model cannot be null");
    }
    this.model = model;
  }

  /**
   * Returns a read-only view of the game state.
   *
   * @return the model's read-only interface
   */
  public ROAzulModel getModel() {
    return model;
  }

  /**
   * Drafts a color from a factory for the player whose turn it is.
   *
   * @param player the acting player index
   * @param factoryIndex the factory to draft from
   * @param tile the tile color to take
   * @param patternLineIndex the destination pattern line, or
   *                         {@code Board.FLOOR_LINE} for the floor
   * @throws IllegalArgumentException if the player index or draft is invalid
   * @throws IllegalStateException if it is not the player's turn or drafting
   *                               is unavailable
   */
  public void takeFromFactory(int player, int factoryIndex, Tile tile,
                              int patternLineIndex) {
    requireCurrentPlayer(player);
    model.takeFromFactory(factoryIndex, tile, patternLineIndex);
  }

  /**
   * Drafts a color from the center for the player whose turn it is.
   *
   * @param player the acting player index
   * @param tile the tile color to take
   * @param patternLineIndex the destination pattern line, or
   *                         {@code Board.FLOOR_LINE} for the floor
   * @throws IllegalArgumentException if the player index or draft is invalid
   * @throws IllegalStateException if it is not the player's turn or drafting
   *                               is unavailable
   */
  public void takeFromCenter(int player, Tile tile, int patternLineIndex) {
    requireCurrentPlayer(player);
    model.takeFromCenter(tile, patternLineIndex);
  }

  /**
   * Chooses a wall cell for a player's completed pattern line on a complicated
   * board.
   *
   * <p>Wall choices can be made only after all draftable tiles in the round
   * have been taken and before the round is finished.</p>
   *
   * @param player the player whose pattern line is being placed
   * @param patternLineIndex the completed pattern line
   * @param row the target wall row
   * @param col the target wall column
   * @throws IllegalArgumentException if the player index or wall placement is
   *                                  invalid, or the line is not full
   * @throws IllegalStateException if the round is not ready for resolution
   */
  public void setWallPlacement(int player, int patternLineIndex, int row, int col) {
    requirePlayerIndex(player);
    requireRoundResolution();
    if (!model.getPlayerBoard(player).getPatternLine(patternLineIndex).isFull()) {
      throw new IllegalArgumentException("Only a full pattern line can be placed");
    }
    model.setWallPlacement(player, patternLineIndex, row, col);
  }

  /**
   * Resolves the round, applying scores and penalties and starting the next
   * round unless the game ends.
   *
   * @throws IllegalStateException if the round still has draftable tiles or
   *                                the game is already over
   */
  public void finishRound() {
    finishRound(false);
  }

  /**
   * Resolves the round, optionally waiting before factory setup for the next
   * round.
   *
   * @param deferFactoryRefill whether to wait for manually entered factories
   * @throws IllegalStateException if the round is not ready to resolve or the
   *                                game is already over
   */
  public void finishRound(boolean deferFactoryRefill) {
    if (model.isGameOver()) {
      throw new IllegalStateException("The game is over");
    }
    if (!model.isRoundOver()) {
      throw new IllegalStateException("The round still has draftable tiles");
    }
    model.finishRound(deferFactoryRefill);
  }

  /**
   * Sets factory contents after a round has been resolved in manual setup mode.
   *
   * @param factories one list of tiles for each configured factory
   */
  public void setManualFactoryContents(List<List<Tile>> factories) {
    model.setManualFactoryContents(factories);
  }

  private void requireCurrentPlayer(int player) {
    requirePlayerIndex(player);
    if (model.isGameOver()) {
      throw new IllegalStateException("The game is over");
    }
    if (model.isRoundOver()) {
      throw new IllegalStateException("The round is ready to resolve");
    }
    if (player != model.getCurrentPlayer()) {
      throw new IllegalStateException("It is not player " + player + "'s turn");
    }
  }

  private void requirePlayerIndex(int player) {
    if (player < 0 || player >= model.getNumPlayers()) {
      throw new IllegalArgumentException("Player index is out of range");
    }
  }

  private void requireRoundResolution() {
    if (model.isGameOver()) {
      throw new IllegalStateException("The game is over");
    }
    if (!model.isRoundOver()) {
      throw new IllegalStateException("Wall placement is only available after drafting ends");
    }
  }
}
