package Model;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Provides read-only access to the state of an Azul game.
 *
 * <p>Clients such as a user interface or an AI can inspect the shared tile
 * supply and player boards through this interface without changing the game.</p>
 */
public interface ROAzulModel {

  /**
   * Returns the factories currently used to draft tiles.
   *
   * @return the set of factory tile groups
   */
  Set<Group> getAllFactories();

  /**
   * Returns factory snapshots in stable index order.
   *
   * @return the configured factory slots, including empty slots
   */
  List<Group> getFactories();

  /**
   * Returns the number of factories in the current game.
   *
   * @return the factory count
   */
  int getNumFactories();

  /**
   * Returns the tiles currently available in the center.
   *
   * @return center tile counts by color
   */
  Map<Tile, Integer> getCenter();

  /**
   * Returns the tiles remaining in the shared supply bag.
   *
   * @return bag tile counts by color
   */
  Map<Tile, Integer> getBag();

  /**
   * Returns the tiles set aside in the shared discard bowl.
   *
   * @return bowl tile counts by color
   */
  Map<Tile, Integer> getBowl();

  /**
   * Returns the number of players in this game.
   *
   * @return a value from 2 through 4
   */
  int getNumPlayers();

  /**
   * Returns the index of the player whose turn it is.
   *
   * @return the current player index, starting at zero
   */
  int getCurrentPlayer();

  /**
   * Returns the player who starts the current round.
   *
   * @return the starting player index
   */
  int getStartingPlayer();

  /**
   * Returns the one-based number of the current round.
   *
   * @return the current round number
   */
  int getRoundNumber();

  /**
   * Checks whether all factories and colored center tiles have been drafted.
   *
   * @return {@code true} when the round is ready to be resolved
   */
  boolean isRoundOver();

  /**
   * Checks whether no further rounds can be played.
   *
   * @return {@code true} after the game-ending row or supply exhaustion
   */
  boolean isGameOver();

  /**
   * Projects the round using the pattern lines already full and the current wall placements.
   * The classic-wall estimate counts how many more one-tile round placements the closest row
   * needs. It is zero if the current placements will end the game or the game has already ended.
   * Open placement has no round estimate while further wall placements are needed.
   *
   * @return immutable projections for all players in seat order
   */
  RoundProjection getRoundProjection();

  /**
   * Returns the board belonging to the requested player.
   *
   * @param player the player index
   * @return a detached snapshot of the selected player's board
   */
  Board getPlayerBoard(int player);
}
