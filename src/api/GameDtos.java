package api;

import Model.RoundProjection;
import Model.Tile;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

public final class GameDtos {
  private GameDtos() {
  }

  public record StartGameRequest(
      @NotNull @Size(min = 1, max = 4) List<@NotBlank String> playerNames,
      Boolean simpleBoard,
      Boolean manualFactorySetup,
      String opponentModel,
      String aiSearch) {
  }

  public record AiModelOption(String id, String label, boolean supportsRoundSearch) {
  }

  public record AiMove(Integer factoryIndex, Tile tile, int patternLineIndex) {
  }

  public record ManualFactorySetupRequest(@NotNull List<List<Tile>> factories) {
  }

  public record FactoryDraftRequest(
      @NotNull @Min(0) Integer factoryIndex,
      @NotNull Tile tile,
      @NotNull @Min(-1) @Max(4) Integer patternLineIndex) {
  }

  public record CenterDraftRequest(
      @NotNull Tile tile,
      @NotNull @Min(-1) @Max(4) Integer patternLineIndex) {
  }

  public record WallPlacementRequest(
      @NotNull @Min(0) @Max(3) Integer playerIndex,
      @NotNull @Min(0) @Max(4) Integer patternLineIndex,
      @NotNull @Min(0) @Max(4) Integer row,
      @NotNull @Min(0) @Max(4) Integer column) {
  }

  public record GameStateResponse(
      int numPlayers,
      int currentPlayerIndex,
      String currentPlayerName,
      int startingPlayerIndex,
      int roundNumber,
      boolean roundOver,
      boolean gameOver,
      Integer minimumRoundsRemaining,
      boolean willEndThisRound,
      boolean simpleBoard,
      boolean manualFactorySetup,
      boolean awaitingFactorySetup,
      int numFactories,
      boolean canUndo,
      List<FactoryState> factories,
      Map<Tile, Integer> center,
      Map<Tile, Integer> bag,
      Map<Tile, Integer> bowl,
      List<PlayerState> players,
      AiMove lastAiMove,
      boolean aiThinking,
      String aiSearchError) {
  }

  public record FactoryState(int index, Map<Tile, Integer> tiles) {
  }

  public record PlayerState(
      int index,
      String name,
      String aiModel,
      int score,
      RoundProjection.Player roundProjection,
      List<List<Tile>> wall,
      List<PatternLineState> patternLines,
      Map<Tile, Integer> floorTiles,
      int floorLineCount,
      int floorPenalty) {
  }

  public record PatternLineState(
      int index,
      int capacity,
      int count,
      Tile tile,
      boolean full,
      Integer plannedRow,
      Integer plannedColumn) {
  }

  public record ApiErrorResponse(String message) {
  }
}
