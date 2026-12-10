package api;

import api.GameDtos.AiModelOption;
import api.GameDtos.CenterDraftRequest;
import api.GameDtos.FactoryDraftRequest;
import api.GameDtos.GameStateResponse;
import api.GameDtos.ManualFactorySetupRequest;
import api.GameDtos.StartGameRequest;
import api.GameDtos.WallPlacementRequest;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/game")
public class GameRestController {
  private final GameService gameService;

  public GameRestController(GameService gameService) {
    this.gameService = gameService;
  }

  @PostMapping
  public ResponseEntity<GameStateResponse> startGame(
      @Valid @RequestBody StartGameRequest request) {
    boolean simpleBoard = request.simpleBoard() == null || request.simpleBoard();
    boolean manualFactorySetup = request.manualFactorySetup() != null
        && request.manualFactorySetup();
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(gameService.startGame(
            request.playerNames(), simpleBoard, manualFactorySetup, request.opponentModel(),
            request.aiSearch()));
  }

  @GetMapping("/ai-models")
  public List<AiModelOption> getAiModels() {
    return AiOpponent.listModels();
  }

  @GetMapping
  public GameStateResponse getState() {
    return gameService.getState();
  }

  @PostMapping("/actions/factory")
  public GameStateResponse draftFromFactory(
      @Valid @RequestBody FactoryDraftRequest request) {
    return gameService.draftFromFactory(
        request.factoryIndex(), request.tile(), request.patternLineIndex());
  }

  @PostMapping("/actions/center")
  public GameStateResponse draftFromCenter(
      @Valid @RequestBody CenterDraftRequest request) {
    return gameService.draftFromCenter(request.tile(), request.patternLineIndex());
  }

  @PostMapping("/actions/wall-placement")
  public GameStateResponse setWallPlacement(
      @Valid @RequestBody WallPlacementRequest request) {
    return gameService.setWallPlacement(
        request.playerIndex(), request.patternLineIndex(), request.row(), request.column());
  }

  @PostMapping("/actions/finish-round")
  public GameStateResponse finishRound() {
    return gameService.finishRound();
  }

  @PostMapping("/actions/factories/manual")
  public GameStateResponse setManualFactoryContents(
      @Valid @RequestBody ManualFactorySetupRequest request) {
    return gameService.setManualFactoryContents(request.factories());
  }

  @PostMapping("/actions/undo")
  public GameStateResponse undo() {
    return gameService.undo();
  }
}
