package api;

import Controller.AzulController;
import Model.AzulModel;
import Model.Board;
import Model.Group;
import Model.PatternLine;
import Model.ROAzulModel;
import Model.Tile;
import api.GameDtos.FactoryState;
import api.GameDtos.GameStateResponse;
import api.GameDtos.PatternLineState;
import api.GameDtos.PlayerState;

import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

@Service
public class GameService {
  private GameSession game;

  public synchronized GameStateResponse startGame(List<String> requestedNames, boolean simpleBoard) {
    return startGame(requestedNames, simpleBoard, false);
  }

  public synchronized GameStateResponse startGame(
      List<String> requestedNames, boolean simpleBoard, boolean manualFactorySetup) {
    if (requestedNames == null || requestedNames.size() < 2 || requestedNames.size() > 4) {
      throw new IllegalArgumentException("Azul requires between 2 and 4 player names");
    }
    List<String> names = new ArrayList<>();
    for (String requestedName : requestedNames) {
      if (requestedName == null || requestedName.trim().isEmpty()) {
        throw new IllegalArgumentException("Player names cannot be blank");
      }
      names.add(requestedName.trim());
    }
    game = new GameSession(
        names, new AzulModel(names.size(), simpleBoard, manualFactorySetup), manualFactorySetup);
    return currentState();
  }

  public synchronized GameStateResponse getState() {
    requireGame();
    return currentState();
  }

  public synchronized GameStateResponse draftFromFactory(
      int factoryIndex, Tile tile, int patternLineIndex) {
    requireGame();
    applyAction(() -> game.controller.takeFromFactory(
        game.model.getCurrentPlayer(), factoryIndex, tile, patternLineIndex));
    return currentState();
  }

  public synchronized GameStateResponse draftFromCenter(Tile tile, int patternLineIndex) {
    requireGame();
    applyAction(() -> game.controller.takeFromCenter(
        game.model.getCurrentPlayer(), tile, patternLineIndex));
    return currentState();
  }

  public synchronized GameStateResponse setWallPlacement(
      int playerIndex, int patternLineIndex, int row, int column) {
    requireGame();
    applyAction(() -> game.controller.setWallPlacement(
        playerIndex, patternLineIndex, row, column));
    return currentState();
  }

  public synchronized GameStateResponse finishRound() {
    requireGame();
    applyAction(() -> game.controller.finishRound(game.manualFactorySetup));
    return currentState();
  }

  public synchronized GameStateResponse setManualFactoryContents(List<List<Tile>> factories) {
    requireGame();
    if (!game.manualFactorySetup) {
      throw new IllegalStateException("Manual factory setup is not enabled");
    }
    applyAction(() -> game.controller.setManualFactoryContents(factories));
    return currentState();
  }

  public synchronized GameStateResponse undo() {
    requireGame();
    if (game.history.isEmpty()) {
      throw new IllegalStateException("There is no game action to undo");
    }
    game.model = game.history.pop();
    game.controller = new AzulController(game.model);
    return currentState();
  }

  private void applyAction(Runnable action) {
    AzulModel before = game.model.copy();
    try {
      action.run();
    } catch (RuntimeException exception) {
      game.model = before;
      game.controller = new AzulController(before);
      throw exception;
    }
    game.history.push(before);
  }

  private void requireGame() {
    if (game == null) {
      throw new NoSuchElementException("No game has been started");
    }
  }

  private GameStateResponse currentState() {
    ROAzulModel model = game.model;
    List<FactoryState> factories = new ArrayList<>();
    List<Group> groups = model.getFactories();
    for (int i = 0; i < groups.size(); i++) {
      factories.add(new FactoryState(i, groups.get(i).getTiles()));
    }

    List<PlayerState> players = new ArrayList<>();
    for (int player = 0; player < model.getNumPlayers(); player++) {
      Board board = model.getPlayerBoard(player);
      List<List<Tile>> wall = new ArrayList<>();
      for (Tile[] row : board.getWall()) {
        List<Tile> cells = new ArrayList<>();
        for (Tile tile : row) {
          cells.add(tile);
        }
        wall.add(cells);
      }
      List<PatternLineState> patternLines = new ArrayList<>();
      for (int lineIndex = 0; lineIndex < 5; lineIndex++) {
        PatternLine line = board.getPatternLine(lineIndex);
        int[] plannedPlacement = board.getPlannedWallPlacement(lineIndex);
        patternLines.add(new PatternLineState(
            lineIndex,
            line.getCAPACITY(),
            line.getCount(),
            line.getType(),
            line.isFull(),
            plannedPlacement == null ? null : plannedPlacement[0],
            plannedPlacement == null ? null : plannedPlacement[1]));
      }
      players.add(new PlayerState(
          player,
          game.playerNames.get(player),
          board.getScore(),
          wall,
          patternLines,
          board.getFloorTiles(),
          board.getFloorLineCount(),
          board.getFloorPenalty()));
    }

    return new GameStateResponse(
        model.getNumPlayers(),
        model.getCurrentPlayer(),
        game.playerNames.get(model.getCurrentPlayer()),
        model.getStartingPlayer(),
        model.getRoundNumber(),
        model.isRoundOver(),
        model.isGameOver(),
        game.model.isSimpleBoard(),
        game.manualFactorySetup,
        game.model.isAwaitingFactorySetup(),
        model.getNumFactories(),
        !game.history.isEmpty(),
        factories,
        model.getCenter(),
        model.getBag(),
        model.getBowl(),
        players);
  }

  private static final class GameSession {
    private final List<String> playerNames;
    private final Deque<AzulModel> history;
    private final boolean manualFactorySetup;
    private AzulModel model;
    private AzulController controller;

    private GameSession(
        List<String> playerNames, AzulModel model, boolean manualFactorySetup) {
      this.playerNames = List.copyOf(playerNames);
      this.history = new ArrayDeque<>();
      this.manualFactorySetup = manualFactorySetup;
      this.model = model;
      this.controller = new AzulController(model);
    }
  }
}
