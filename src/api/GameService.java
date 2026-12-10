package api;

import AI.AzulAction;
import Controller.AzulController;
import Model.AzulModel;
import Model.Board;
import Model.Group;
import Model.PatternLine;
import Model.ROAzulModel;
import Model.RoundProjection;
import Model.Tile;
import api.GameDtos.AiMove;
import api.GameDtos.FactoryState;
import api.GameDtos.GameStateResponse;
import api.GameDtos.PatternLineState;
import api.GameDtos.PlayerState;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Service
public class GameService {
  private static final int AI_PLAYER_INDEX = 1;
  private static final Logger LOG = LoggerFactory.getLogger(GameService.class);
  private final ThreadPoolExecutor roundSearchWorker;
  private GameSession game;

  public GameService() {
    this(new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1), work -> {
      Thread worker = new Thread(work, "azul-round-search");
      worker.setDaemon(true);
      return worker;
    }));
  }

  GameService(ThreadPoolExecutor roundSearchWorker) {
    this.roundSearchWorker = roundSearchWorker;
  }

  public synchronized GameStateResponse startGame(List<String> requestedNames, boolean simpleBoard) {
    return startGame(requestedNames, simpleBoard, false);
  }

  public synchronized GameStateResponse startGame(
      List<String> requestedNames, boolean simpleBoard, boolean manualFactorySetup) {
    return startGame(requestedNames, simpleBoard, manualFactorySetup, null);
  }

  public synchronized GameStateResponse startGame(
      List<String> requestedNames, boolean simpleBoard, boolean manualFactorySetup,
      String opponentModel) {
    return startGame(requestedNames, simpleBoard, manualFactorySetup, opponentModel, null);
  }

  public synchronized GameStateResponse startGame(
      List<String> requestedNames, boolean simpleBoard, boolean manualFactorySetup,
      String opponentModel, String aiSearch) {
    boolean exactRound = "round".equals(aiSearch);
    if (aiSearch != null && !exactRound && !"fixed".equals(aiSearch)) {
      throw new IllegalArgumentException("AI search must be fixed or round");
    }
    if (exactRound && opponentModel == null) {
      throw new IllegalArgumentException("Exact round search requires an NNUE opponent");
    }
    if (opponentModel != null) {
      if (requestedNames == null || requestedNames.size() != 1 || !simpleBoard) {
        throw new IllegalArgumentException("AI games require one human player and the classic wall");
      }
    } else if (requestedNames == null || requestedNames.size() < 2 || requestedNames.size() > 4) {
      throw new IllegalArgumentException("Azul requires between 2 and 4 player names");
    }
    List<String> names = new ArrayList<>();
    for (String requestedName : requestedNames) {
      if (requestedName == null || requestedName.trim().isEmpty()) {
        throw new IllegalArgumentException("Player names cannot be blank");
      }
      names.add(requestedName.trim());
    }
    int playerCount = opponentModel == null ? names.size() : 2;
    AzulModel model = new AzulModel(playerCount, simpleBoard, manualFactorySetup);
    AiOpponent opponent = opponentModel == null ? null
        : AiOpponent.load(opponentModel, model, exactRound);
    if (opponent != null) {
      names.add("AI (" + opponent.option().label() + ")");
    }
    GameSession previousGame = game;
    game = new GameSession(names, model, manualFactorySetup, opponent);
    if (previousGame != null) {
      cancelAiSearch(previousGame);
      previousGame.closeOpponent();
    }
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
    cancelAiSearch(game);
    game.restore(game.history.pop());
    game.aiSearchError = null;
    return currentState();
  }

  private void applyAction(Runnable action) {
    if (game.pendingAiMove != null) {
      throw new IllegalStateException("The AI is still choosing a draft");
    }
    Snapshot before = new Snapshot(game.model.copy(), game.lastAiMove);
    try {
      action.run();
      game.lastAiMove = null;
      playAiTurn();
    } catch (RuntimeException exception) {
      game.restore(before);
      throw exception;
    }
    game.history.push(before);
    game.aiSearchError = null;
  }

  private void playAiTurn() {
    if (game.opponent == null || game.model.getCurrentPlayer() != AI_PLAYER_INDEX
        || game.model.isGameOver() || game.model.isRoundOver()
        || game.model.isAwaitingFactorySetup()) {
      return;
    }
    if (game.opponent.exactRound()) {
      startAiSearch(game);
    } else {
      applyAiMove(game, game.opponent.chooseMove(game.model, game.history.size()));
    }
  }

  private void startAiSearch(GameSession session) {
    Object token = new Object();
    AzulModel position = session.model.copy();
    int actionNumber = session.history.size();
    FutureTask<AzulAction> task = new FutureTask<>(
        () -> session.opponent.chooseMove(position, actionNumber)) {
      @Override
      protected void done() {
        if (isCancelled()) {
          return;
        }
        try {
          completeAiSearch(session, token, get(), null);
        } catch (ExecutionException exception) {
          completeAiSearch(session, token, null, exception.getCause());
        } catch (InterruptedException exception) {
          Thread.currentThread().interrupt();
          completeAiSearch(session, token, null, exception);
        }
      }
    };
    session.pendingAiMove = new PendingAiMove(token, task);
    try {
      roundSearchWorker.execute(task);
    } catch (RuntimeException exception) {
      session.pendingAiMove = null;
      throw exception;
    }
  }

  private synchronized void completeAiSearch(GameSession session, Object token, AzulAction move,
      Throwable failure) {
    if (game != session || session.pendingAiMove == null || session.pendingAiMove.token() != token) {
      return;
    }
    session.pendingAiMove = null;
    if (failure == null) {
      try {
        applyAiMove(session, move);
        return;
      } catch (RuntimeException exception) {
        failure = exception;
      }
    }
    session.restore(session.history.pop());
    session.aiSearchError = "AI search failed. Try the move again.";
    LOG.warn("Could not complete exact Azul round search", failure);
  }

  private void cancelAiSearch(GameSession session) {
    if (session.pendingAiMove != null) {
      FutureTask<AzulAction> task = session.pendingAiMove.task();
      session.pendingAiMove = null;
      task.cancel(true);
      roundSearchWorker.remove(task);
    }
  }

  private static void applyAiMove(GameSession session, AzulAction move) {
    move.apply(session.model);
    session.lastAiMove = new AiMove(
        move.getSource() == AzulAction.CENTER_SOURCE ? null : move.getSource(),
        move.getTile(),
        move.getDestination() == AzulAction.FLOOR_DESTINATION
            ? Board.FLOOR_LINE : move.getDestination());
  }

  @PreDestroy
  synchronized void close() {
    if (game != null) {
      cancelAiSearch(game);
      game.closeOpponent();
    }
    roundSearchWorker.shutdownNow();
  }

  private void requireGame() {
    if (game == null) {
      throw new NoSuchElementException("No game has been started");
    }
  }

  private GameStateResponse currentState() {
    ROAzulModel model = game.model;
    RoundProjection roundProjection = model.getRoundProjection();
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
          player == AI_PLAYER_INDEX && game.opponent != null ? game.opponent.option().id() : null,
          board.getScore(),
          roundProjection.players().get(player),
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
        roundProjection.minimumRoundsRemaining(),
        roundProjection.willEndThisRound(),
        game.model.isSimpleBoard(),
        game.manualFactorySetup,
        game.model.isAwaitingFactorySetup(),
        model.getNumFactories(),
        !game.history.isEmpty(),
        factories,
        model.getCenter(),
        model.getBag(),
        model.getBowl(),
        players,
        game.lastAiMove,
        game.pendingAiMove != null,
        game.aiSearchError);
  }

  private record Snapshot(AzulModel model, AiMove lastAiMove) {
  }

  private record PendingAiMove(Object token, FutureTask<AzulAction> task) {
  }

  private static final class GameSession {
    private final List<String> playerNames;
    private final Deque<Snapshot> history = new ArrayDeque<>();
    private final boolean manualFactorySetup;
    private final AiOpponent opponent;
    private AzulModel model;
    private AzulController controller;
    private AiMove lastAiMove;
    private PendingAiMove pendingAiMove;
    private String aiSearchError;

    private GameSession(
        List<String> playerNames, AzulModel model, boolean manualFactorySetup, AiOpponent opponent) {
      this.playerNames = List.copyOf(playerNames);
      this.manualFactorySetup = manualFactorySetup;
      this.opponent = opponent;
      this.model = model;
      this.controller = new AzulController(model);
    }

    private void restore(Snapshot snapshot) {
      model = snapshot.model();
      controller = new AzulController(model);
      lastAiMove = snapshot.lastAiMove();
    }

    private void closeOpponent() {
      if (opponent != null) {
        opponent.close();
      }
    }
  }
}
