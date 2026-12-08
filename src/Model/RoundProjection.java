package Model;

import java.util.List;

/** Estimates the result of scoring the currently completed pattern lines. */
public record RoundProjection(
    Integer minimumRoundsRemaining,
    boolean willEndThisRound,
    List<Player> players) {

  public RoundProjection {
    players = List.copyOf(players);
  }

  /** A player's score, penalties, carryover, and closest wall row after projecting placements. */
  public record Player(
      int scoreBeforeFloor,
      int projectedScore,
      int bonusPoints,
      int floorPenalty,
      int unfinishedPatternTiles,
      int wallRowSpacesRemaining) {
  }
}
