import { useState } from "react";
import type { DragEvent } from "react";
import {
  draftFromCenter,
  draftFromFactory,
  finishRound,
  placeWallTile,
  setManualFactories,
  undo,
} from "./api";
import type {
  Color,
  FactoryState,
  GameState,
  PlayerState,
  Tile,
} from "./types";

const COLORS: Color[] = ["BLUE", "YELLOW", "RED", "BLACK", "ICE"];
const DRAG_TYPE = "application/x-azul-tile";
const WALL_PATTERN: Color[][] = [
  ["BLUE", "YELLOW", "RED", "BLACK", "ICE"],
  ["ICE", "BLUE", "YELLOW", "RED", "BLACK"],
  ["BLACK", "ICE", "BLUE", "YELLOW", "RED"],
  ["RED", "BLACK", "ICE", "BLUE", "YELLOW"],
  ["YELLOW", "RED", "BLACK", "ICE", "BLUE"],
];

type DraftSource =
  | { type: "factory"; factoryIndex: number }
  | { type: "center" };

interface DraftSelection {
  source: DraftSource;
  tile: Color;
}

type DragPayload = DraftSelection;

interface AzulTableProps {
  game: GameState;
  busy: boolean;
  error: string;
  perform: (action: () => Promise<GameState>) => Promise<boolean>;
  onBackHome: () => void;
  onErrorClear: () => void;
}

type SeatPosition = "top" | "left" | "right";

function tileName(tile: Tile): string {
  return tile === "ICE" ? "Ice" : tile.charAt(0) + tile.slice(1).toLowerCase();
}

function totalTiles(tiles: Partial<Record<Tile, number>>): number {
  return Object.values(tiles).reduce((total, count) => total + (count ?? 0), 0);
}

function readDragPayload(event: DragEvent<HTMLElement>): DragPayload | null {
  const raw = event.dataTransfer.getData(DRAG_TYPE);
  if (!raw) {
    return null;
  }
  try {
    const value: unknown = JSON.parse(raw);
    if (typeof value !== "object" || value === null || !("tile" in value) || !("source" in value)) {
      return null;
    }
    const tile = value.tile;
    const source = value.source;
    if (typeof tile !== "string" || !COLORS.includes(tile as Color)) {
      return null;
    }
    if (typeof source !== "object" || source === null || !("type" in source)) {
      return null;
    }
    if (source.type === "center") {
      return { tile: tile as Color, source: { type: "center" } };
    }
    if (
      source.type === "factory" &&
      "factoryIndex" in source &&
      typeof source.factoryIndex === "number"
    ) {
      return {
        tile: tile as Color,
        source: { type: "factory", factoryIndex: source.factoryIndex },
      };
    }
    return null;
  } catch {
    return null;
  }
}

function seatPositions(playerCount: number): SeatPosition[] {
  if (playerCount === 2) {
    return ["top"];
  }
  if (playerCount === 3) {
    return ["left", "right"];
  }
  return ["left", "top", "right"];
}

function AzulTable({
  game,
  busy,
  error,
  perform,
  onBackHome,
  onErrorClear,
}: AzulTableProps) {
  const [pendingDraft, setPendingDraft] = useState<DraftSelection | null>(null);
  const [expandedPlayer, setExpandedPlayer] = useState<number | null>(null);

  const aiOpponent = game.players.find((player) => player.aiModel);
  const bottomPlayerIndex = aiOpponent ? 0 : game.currentPlayerIndex;
  const activePlayer = game.players[bottomPlayerIndex];
  const canDraft = !busy && !game.aiThinking && !game.roundOver && !game.gameOver
    && !game.awaitingFactorySetup && game.currentPlayerIndex === bottomPlayerIndex;
  const lastAiMove = game.lastAiMove;
  const aiMoveSource = lastAiMove?.factoryIndex == null
    ? "the center"
    : `factory ${lastAiMove.factoryIndex + 1}`;
  const pendingSource = pendingDraft?.source;
  const opponentSeats = seatPositions(game.numPlayers).map((position, offset) => ({
    position,
    player:
      game.players[(bottomPlayerIndex + offset + 1) % game.numPlayers],
  }));
  const pendingCount = pendingDraft && pendingSource
    ? pendingSource.type === "center"
      ? game.center[pendingDraft.tile] ?? 0
      : game.factories.find(
          (factory) => factory.index === pendingSource.factoryIndex,
        )?.tiles[pendingDraft.tile] ?? 0
    : 0;

  async function draftInto(selection: DraftSelection, patternLineIndex: number) {
    if (!canDraft) {
      return;
    }
    const succeeded = await perform(() =>
      selection.source.type === "center"
        ? draftFromCenter(selection.tile, patternLineIndex)
        : draftFromFactory(
            selection.source.factoryIndex,
            selection.tile,
            patternLineIndex,
          ),
    );
    if (succeeded) {
      setPendingDraft(null);
    }
  }

  function chooseTile(source: DraftSource, tile: Color) {
    setPendingDraft({ source, tile });
    onErrorClear();
  }

  function handleDrop(
    event: DragEvent<HTMLElement>,
    patternLineIndex: number,
  ) {
    event.preventDefault();
    if (!canDraft) {
      return;
    }
    const selection = readDragPayload(event);
    if (selection) {
      void draftInto(selection, patternLineIndex);
    }
  }

  return (
    <main className="table-page">
      <header className="table-topbar">
        <div className="table-brand">
          <div className="brand-tiles" aria-hidden="true">
            {COLORS.map((color) => (
              <span className={`tile-${color.toLowerCase()}`} key={color} />
            ))}
          </div>
          <div>
            <p className="eyebrow">A game at your table</p>
            <h1>Azul</h1>
          </div>
          <span className="round-stamp">ROUND {game.roundNumber}</span>
        </div>
        <div className="topbar-actions">
          {!game.awaitingFactorySetup && (
            <button
              className="table-button button-undo"
              disabled={!game.canUndo || busy}
              onClick={() => void perform(undo)}
            >
              <span aria-hidden="true">↶</span> Undo
            </button>
          )}
          <button className="table-button button-back" onClick={onBackHome}>
            Leave table
          </button>
        </div>
      </header>

      {!game.awaitingFactorySetup && (
        <section className="turn-ribbon" aria-live="polite">
          <span className="turn-ribbon-icon" aria-hidden="true">
            {game.gameOver ? "✦" : game.roundOver ? "◇" : "●"}
          </span>
          <div>
            <strong>
              {game.gameOver
                ? "The final wall is complete"
                : game.roundOver
                  ? "The factories are empty"
                  : game.aiThinking ? "AI is thinking"
                    : aiOpponent ? "Your turn" : `${game.currentPlayerName} is choosing tiles`}
            </strong>
            {game.gameOver && <span>Final scores are shown around the table.</span>}
            {game.roundOver && !game.gameOver && (
              <span>
                {game.simpleBoard ? "Score the round."
                  : "Set any open-wall placements, then score the round."}
              </span>
            )}
            {game.willEndThisRound && (
              <span>{game.simpleBoard ? "This is the final round." : "Projected final round."}</span>
            )}
            {!game.gameOver && !game.willEndThisRound && game.minimumRoundsRemaining !== null && (
              <span>
                Closest wall row needs {game.minimumRoundsRemaining} more{" "}
                {game.minimumRoundsRemaining === 1 ? "tile" : "tiles"}.
              </span>
            )}
            {!aiOpponent && !game.roundOver && !game.gameOver && (
              <span>Their board is at the bottom of the table.</span>
            )}
            {aiOpponent && lastAiMove && (
              <span>
                {aiOpponent.name} drafted {tileName(lastAiMove.tile).toLowerCase()} from {aiMoveSource}{" "}
                {lastAiMove.patternLineIndex === -1
                  ? "onto the floor."
                  : `into pattern line ${lastAiMove.patternLineIndex + 1}.`}
              </span>
            )}
          </div>
          {!game.gameOver && !aiOpponent && <b className="your-turn-chip">AT THE BOTTOM</b>}
        </section>
      )}

      {error && <ErrorBanner message={error} />}

      <section
        aria-busy={busy || game.aiThinking}
        className={`azul-table players-${game.numPlayers} ${
          game.awaitingFactorySetup ? "factory-setup-table" : ""
        }`}
      >
        {game.awaitingFactorySetup ? (
          <div className="table-center setup-center">
            <section className="factory-display">
              <div className="display-heading">
                <div>
                  <p className="eyebrow">Shared play area</p>
                  <h2>The factories</h2>
                </div>
                <span className="factory-count">{game.numFactories} FACTORIES</span>
              </div>
              <ManualFactorySetup
                busy={busy}
                game={game}
                onSubmit={(factories) =>
                  perform(() => setManualFactories(factories))
                }
              />
            </section>
          </div>
        ) : (
          <>
            {opponentSeats.map(({ position, player }) => (
              <button
                aria-label={`View ${player.name}'s board`}
                className={`opponent-seat seat-${position}`}
                key={player.index}
                onClick={() => setExpandedPlayer(player.index)}
              >
                <PlayerBoard
                  compact
                  current={false}
                  player={player}
                  simpleBoard={game.simpleBoard}
                />
              </button>
            ))}

            <div className="table-center">
              <section className="factory-display">
                <div className="display-heading">
                  <div>
                    <p className="eyebrow">Shared play area</p>
                    <h2>The factories</h2>
                  </div>
                  <span className="factory-count">
                    {game.numFactories} FACTORIES
                  </span>
                </div>
                <div className="market-layout">
                  <div className="factory-grid">
                    {game.factories.map((factory) => (
                      <Factory
                        busy={!canDraft}
                        factory={factory}
                        key={factory.index}
                        onChoose={(tile) =>
                          chooseTile(
                            { type: "factory", factoryIndex: factory.index },
                            tile,
                          )
                        }
                        selected={
                          pendingDraft?.source.type === "factory" &&
                          pendingDraft.source.factoryIndex === factory.index
                        }
                      />
                    ))}
                  </div>
                  <CenterPool
                    busy={!canDraft}
                    center={game.center}
                    onChoose={(tile) => chooseTile({ type: "center" }, tile)}
                    selected={pendingDraft?.source.type === "center"}
                  />
                </div>
                <div className="supply-strip">
                  <span>
                    Bag <b>{totalTiles(game.bag)}</b>
                  </span>
                  <span>
                    Discard bowl <b>{totalTiles(game.bowl)}</b>
                  </span>
                </div>
              </section>
              <p className="table-instruction">
                Drag a tile to a pattern line, or click it to choose on your
                board.
              </p>
            </div>

            {activePlayer && (
              <section className="active-seat seat-bottom">
                <div className="active-seat-label">
                  <span className="active-seat-dot" />
                  <strong>{activePlayer.name}</strong>
                  <span>
                    {activePlayer.roundProjection.projectedScore} PROJECTED POINTS AFTER FLOOR
                  </span>
                </div>
                <PlayerBoard
                  active
                  current
                  disabled={!canDraft}
                  onDrop={handleDrop}
                  player={activePlayer}
                  simpleBoard={game.simpleBoard}
                />
              </section>
            )}
          </>
        )}
      </section>

      {game.roundOver && !game.gameOver && !game.awaitingFactorySetup && (
        <RoundResolution
          busy={busy}
          game={game}
          onFinish={() => void perform(finishRound)}
          onPlace={(playerIndex, lineIndex, row, column) =>
            void perform(() =>
              placeWallTile(playerIndex, lineIndex, row, column),
            )
          }
        />
      )}

      {game.gameOver && <FinalScores players={game.players} />}

      {pendingDraft && activePlayer && (
        <PlacementModal
          busy={!canDraft}
          count={pendingCount}
          game={game}
          onCancel={() => setPendingDraft(null)}
          onDrop={handleDrop}
          onPlace={(lineIndex) => void draftInto(pendingDraft, lineIndex)}
          player={activePlayer}
          selection={pendingDraft}
        />
      )}

      {expandedPlayer !== null && !game.awaitingFactorySetup && (
        <PlayerDetailModal
          onClose={() => setExpandedPlayer(null)}
          player={game.players[expandedPlayer]}
          simpleBoard={game.simpleBoard}
        />
      )}

      {!aiOpponent && !game.awaitingFactorySetup && (
        <footer className="table-footer">
          <span>Local pass-and-play</span>
          <span>Turn order rotates with the seat at the bottom</span>
        </footer>
      )}
    </main>
  );
}

function Factory({
  busy,
  factory,
  onChoose,
  selected,
}: {
  busy: boolean;
  factory: FactoryState;
  onChoose: (tile: Color) => void;
  selected: boolean;
}) {
  return (
    <section className={`factory ${selected ? "factory-selected" : ""}`}>
      <span className="factory-number">{factory.index + 1}</span>
      {totalTiles(factory.tiles) === 0 ? (
        <span className="factory-empty">—</span>
      ) : (
        <TilePile
          counts={factory.tiles}
          disabled={busy}
          onChoose={onChoose}
          source={{ type: "factory", factoryIndex: factory.index }}
        />
      )}
    </section>
  );
}

function CenterPool({
  busy,
  center,
  onChoose,
  selected,
}: {
  busy: boolean;
  center: Partial<Record<Tile, number>>;
  onChoose: (tile: Color) => void;
  selected: boolean;
}) {
  const hasMarker = (center.MARKER ?? 0) > 0;
  return (
    <section className={`center-pool ${selected ? "pool-selected" : ""}`}>
      <span className="center-label">CENTER</span>
      {hasMarker && (
        <span className="first-player-token" title="First-player marker">
          1
        </span>
      )}
      <TilePile
        counts={center}
        disabled={busy}
        onChoose={onChoose}
        source={{ type: "center" }}
      />
    </section>
  );
}

function TilePile({
  counts,
  disabled,
  onChoose,
  source,
}: {
  counts: Partial<Record<Tile, number>>;
  disabled: boolean;
  onChoose: (tile: Color) => void;
  source: DraftSource;
}) {
  const pile = COLORS.flatMap((color) =>
    Array.from({ length: counts[color] ?? 0 }, (_, index) => ({ color, index })),
  );
  if (pile.length === 0) {
    return <span className="pool-empty">empty</span>;
  }

  return (
    <div className="tile-pile">
      {pile.map(({ color, index }) => (
        <button
          aria-label={`Take all ${counts[color]} ${tileName(color)} tiles`}
          className={`physical-tile tile-${color.toLowerCase()}`}
          disabled={disabled}
          draggable={!disabled}
          key={`${color}-${index}`}
          onClick={() => onChoose(color)}
          onDragStart={(event) => {
            event.dataTransfer.setData(
              DRAG_TYPE,
              JSON.stringify({ source, tile: color } satisfies DragPayload),
            );
            event.dataTransfer.effectAllowed = "move";
          }}
          title={`Drag or click to take the ${tileName(color)} group`}
          type="button"
        />
      ))}
    </div>
  );
}

function PlayerBoard({
  player,
  simpleBoard,
  compact = false,
  active = false,
  current = false,
  disabled = true,
  onDrop,
  onChooseLine,
}: {
  player: PlayerState;
  simpleBoard: boolean;
  compact?: boolean;
  active?: boolean;
  current?: boolean;
  disabled?: boolean;
  onDrop?: (event: DragEvent<HTMLElement>, lineIndex: number) => void;
  onChooseLine?: (lineIndex: number) => void;
}) {
  const floorColored = totalTiles(player.floorTiles);
  const floorTokens: Tile[] = COLORS.flatMap((color) =>
    Array.from({ length: player.floorTiles[color] ?? 0 }, () => color),
  );
  if (player.floorLineCount > floorColored) {
    floorTokens.push("MARKER");
  }

  function dragOver(event: DragEvent<HTMLElement>) {
    if (active && !disabled) {
      event.preventDefault();
      event.dataTransfer.dropEffect = "move";
    }
  }

  function dropOnLine(event: DragEvent<HTMLElement>, lineIndex: number) {
    if (active && !disabled) {
      onDrop?.(event, lineIndex);
    }
  }

  return (
    <div
      className={`player-board ${compact ? "board-compact" : ""} ${
        current ? "board-current" : ""
      }`}
    >
      {!compact && (
        <div className="board-heading">
          <span className="board-name">{player.name}</span>
          <span className="board-score">
            {player.roundProjection.scoreBeforeFloor} <small>pts before floor penalty</small>
          </span>
        </div>
      )}
      <div className="board-workspace">
        <div className="wall-section">
          <span className="board-caption">WALL</span>
          <div className={`azul-wall ${compact ? "wall-compact" : ""}`}>
            {player.wall.map((row, rowIndex) =>
              row.map((tile, columnIndex) => {
                const patternColor = simpleBoard
                  ? WALL_PATTERN[rowIndex][columnIndex]
                  : null;
                const shownTile = tile ?? patternColor;
                return (
                  <span
                    aria-label={
                      tile
                        ? `${tileName(tile)} wall tile`
                        : patternColor
                          ? `Empty ${tileName(patternColor)} wall space`
                          : "Empty wall space"
                    }
                    className={[
                      "wall-cell",
                      tile ? "wall-filled" : "wall-empty",
                      shownTile ? `tile-${shownTile.toLowerCase()}` : "",
                      !tile && patternColor ? "wall-pattern" : "",
                    ].join(" ")}
                    key={`${rowIndex}-${columnIndex}`}
                  />
                );
              }),
            )}
          </div>
        </div>

        <div className="lines-section">
          <span className="board-caption">PATTERN LINES</span>
          <div className="pattern-lines">
            {player.patternLines.map((line) => {
              const isDropTarget = active && !disabled && !line.full;
              const rowClass = `pattern-line ${
                isDropTarget ? "line-drop-target" : ""
              } ${line.full ? "line-full" : ""} ${
                onChooseLine ? "line-click-target" : ""
              }`;
              const cells = (
                <>
                  <span className="line-number">{line.index + 1}</span>
                  {Array.from({ length: line.capacity }, (_, index) => {
                    const filled = index < line.count && line.tile;
                    return (
                      <span
                        className={`pattern-slot ${
                          filled ? `tile-${line.tile?.toLowerCase()}` : ""
                        } ${filled ? "slot-filled" : ""}`}
                        key={index}
                      />
                    );
                  })}
                </>
              );
              return onChooseLine ? (
                <button
                  className={rowClass}
                  disabled={disabled || line.full}
                  key={line.index}
                  onClick={() => onChooseLine(line.index)}
                  onDragOver={dragOver}
                  onDrop={(event) => dropOnLine(event, line.index)}
                  type="button"
                >
                  {cells}
                </button>
              ) : (
                <div
                  className={rowClass}
                  key={line.index}
                  onDragOver={dragOver}
                  onDrop={(event) => dropOnLine(event, line.index)}
                >
                  {cells}
                </div>
              );
            })}
          </div>
        </div>
      </div>

      <div
        aria-label="Floor line"
        className={`floor-line ${active && !disabled ? "floor-drop-target" : ""}`}
        onDragOver={dragOver}
        onClick={
          onChooseLine && !disabled ? () => onChooseLine(-1) : undefined
        }
        onKeyDown={(event) => {
          if (
            onChooseLine &&
            !disabled &&
            (event.key === "Enter" || event.key === " ")
          ) {
            event.preventDefault();
            onChooseLine(-1);
          }
        }}
        onDrop={(event) => dropOnLine(event, -1)}
        role={onChooseLine ? "button" : undefined}
        tabIndex={onChooseLine && !disabled ? 0 : undefined}
      >
        <span className="board-caption floor-caption">FLOOR</span>
        <div className="floor-spaces">
          {Array.from({ length: 7 }, (_, index) => {
            const tile = floorTokens[index];
            return (
              <span
                className={`floor-space ${tile ? `tile-${tile.toLowerCase()}` : ""} ${
                  tile ? "floor-filled" : ""
                }`}
                key={index}
              />
            );
          })}
        </div>
        <span className="floor-penalty">{player.floorPenalty}</span>
      </div>
    </div>
  );
}

function PlacementModal({
  busy,
  count,
  game,
  onCancel,
  onDrop,
  onPlace,
  player,
  selection,
}: {
  busy: boolean;
  count: number;
  game: GameState;
  onCancel: () => void;
  onDrop: (event: DragEvent<HTMLElement>, lineIndex: number) => void;
  onPlace: (lineIndex: number) => void;
  player: PlayerState;
  selection: DraftSelection;
}) {
  return (
    <div className="modal-backdrop" onMouseDown={onCancel}>
      <section
        aria-labelledby="placement-title"
        aria-modal="true"
        className="placement-dialog"
        onMouseDown={(event) => event.stopPropagation()}
        role="dialog"
      >
        <header className="dialog-heading">
          <div>
            <p className="eyebrow">Your board</p>
            <h2 id="placement-title">Where should these go?</h2>
          </div>
          <button
            aria-label="Cancel tile placement"
            className="dialog-close"
            onClick={onCancel}
          >
            ×
          </button>
        </header>
        <p className="placement-summary">
          <span className={`physical-tile tile-${selection.tile.toLowerCase()}`} />
          Taking all {count} {tileName(selection.tile)} tile{count === 1 ? "" : "s"}.
          Choose a line or floor space.
        </p>
        <PlayerBoard
          active
          current
          disabled={busy}
          onChooseLine={onPlace}
          onDrop={onDrop}
          player={player}
          simpleBoard={game.simpleBoard}
        />
        <button className="button button-quiet modal-cancel" onClick={onCancel}>
          Cancel
        </button>
      </section>
    </div>
  );
}

function PlayerDetailModal({
  onClose,
  player,
  simpleBoard,
}: {
  onClose: () => void;
  player: PlayerState;
  simpleBoard: boolean;
}) {
  return (
    <div className="modal-backdrop" onMouseDown={onClose}>
      <section
        aria-labelledby="player-detail-title"
        aria-modal="true"
        className="placement-dialog detail-dialog"
        onMouseDown={(event) => event.stopPropagation()}
        role="dialog"
      >
        <header className="dialog-heading">
          <div>
            <p className="eyebrow">Player board</p>
            <h2 id="player-detail-title">{player.name}</h2>
          </div>
          <button
            aria-label="Close player board"
            className="dialog-close"
            onClick={onClose}
          >
            ×
          </button>
        </header>
        <PlayerBoard player={player} simpleBoard={simpleBoard} />
        <div className="detail-score">
          <span>After floor penalty <b>{player.roundProjection.projectedScore}</b></span>
          <span>Floor penalty <b>{player.roundProjection.floorPenalty}</b></span>
          <span>Bonuses included <b>{player.roundProjection.bonusPoints}</b></span>
          <span>Tiles in unfinished lines <b>{player.roundProjection.unfinishedPatternTiles}</b></span>
        </div>
      </section>
    </div>
  );
}

function ManualFactorySetup({
  busy,
  game,
  onSubmit,
}: {
  busy: boolean;
  game: GameState;
  onSubmit: (factories: Color[][]) => Promise<boolean>;
}) {
  const [selectedTiles, setSelectedTiles] = useState<Color[]>([]);
  const availableTiles = totalTiles(game.bag) + totalTiles(game.bowl);
  const requiredTiles = Math.min(game.numFactories * 4, availableTiles);
  const factoryTiles = Array.from(
    { length: game.numFactories },
    (_, index) => selectedTiles.slice(index * 4, index * 4 + 4),
  );

  function chooseTile(color: Color) {
    if (!busy && selectedTiles.length < requiredTiles) {
      setSelectedTiles((tiles) => [...tiles, color]);
    }
  }

  function submit() {
    void onSubmit(factoryTiles);
  }

  return (
    <div className="manual-factory-setup">
      <p className="manual-factory-instruction">
        Click a color to add it to the lowest-numbered factory with space.
      </p>
      <div className="factory-grid manual-factory-grid">
        {factoryTiles.map((tiles, factoryIndex) => (
          <section className="factory" key={factoryIndex}>
            <span className="factory-number">{factoryIndex + 1}</span>
            <div className="tile-pile">
              {tiles.length === 0 ? (
                <span className="factory-empty">—</span>
              ) : (
                tiles.map((color, tileIndex) => (
                  <span
                    aria-label={tileName(color)}
                    className={`physical-tile tile-${color.toLowerCase()}`}
                    key={`${color}-${tileIndex}`}
                  />
                ))
              )}
            </div>
          </section>
        ))}
      </div>
      <div className="manual-tile-picker" aria-label="Choose a tile color">
        {COLORS.map((color) => (
          <button
            aria-label={`Add ${tileName(color)} tile`}
            className="manual-tile-choice"
            disabled={busy || selectedTiles.length >= requiredTiles}
            key={color}
            onClick={() => chooseTile(color)}
            type="button"
          >
            <span className={`physical-tile tile-${color.toLowerCase()}`} />
            <span>{tileName(color)}</span>
          </button>
        ))}
      </div>
      <div className="manual-factory-status" aria-live="polite">
        {selectedTiles.length} of {requiredTiles} tiles placed
      </div>
      <div className="manual-factory-actions">
        <button
          className="table-button"
          disabled={busy || selectedTiles.length === 0}
          onClick={() => setSelectedTiles((tiles) => tiles.slice(0, -1))}
          type="button"
        >
          <span aria-hidden="true">↶</span> Undo
        </button>
        <button
          className="button button-primary"
          disabled={busy || selectedTiles.length !== requiredTiles}
          onClick={submit}
          type="button"
        >
          Complete setup
        </button>
      </div>
    </div>
  );
}

function RoundResolution({
  busy,
  game,
  onFinish,
  onPlace,
}: {
  busy: boolean;
  game: GameState;
  onFinish: () => void;
  onPlace: (
    playerIndex: number,
    lineIndex: number,
    row: number,
    column: number,
  ) => void;
}) {
  const [choices, setChoices] = useState<
    Record<string, { row: string; column: string }>
  >({});
  const fullLines = game.simpleBoard
    ? []
    : game.players.flatMap((player) =>
        player.patternLines
          .filter((line) => line.full)
          .map((line) => ({ player, line })),
      );

  function setChoice(key: string, field: "row" | "column", value: string) {
    setChoices((current) => ({
      ...current,
      [key]: {
        row: current[key]?.row ?? "",
        column: current[key]?.column ?? "",
        [field]: value,
      },
    }));
  }

  return (
    <section className="round-resolution">
      <div>
        <p className="eyebrow">End of round</p>
        <h2>Factories are empty</h2>
        {!game.simpleBoard && (
          <p>
            Choose a legal wall cell for any full line, or let the model place
            it automatically.
          </p>
        )}
      </div>
      {!game.simpleBoard && fullLines.length > 0 && (
        <div className="round-placements">
          {fullLines.map(({ player, line }) => {
            const key = `${player.index}-${line.index}`;
            const choice = choices[key] ?? {
              row: line.plannedRow === null ? "" : String(line.plannedRow),
              column:
                line.plannedColumn === null ? "" : String(line.plannedColumn),
            };
            const alreadyPlaced =
              line.plannedRow !== null && line.plannedColumn !== null;
            return (
              <div className="round-placement" key={key}>
                <strong>
                  {player.name} · line {line.index + 1}
                </strong>
                <label>
                  Row
                  <select
                    disabled={busy}
                    value={choice.row}
                    onChange={(event) => setChoice(key, "row", event.target.value)}
                  >
                    <option value="">Auto</option>
                    {[0, 1, 2, 3, 4].map((row) => (
                      <option key={row} value={row}>
                        {row + 1}
                      </option>
                    ))}
                  </select>
                </label>
                <label>
                  Column
                  <select
                    disabled={busy}
                    value={choice.column}
                    onChange={(event) =>
                      setChoice(key, "column", event.target.value)
                    }
                  >
                    <option value="">Auto</option>
                    {[0, 1, 2, 3, 4].map((column) => (
                      <option key={column} value={column}>
                        {column + 1}
                      </option>
                    ))}
                  </select>
                </label>
                <button
                  className="table-button"
                  disabled={
                    busy ||
                    alreadyPlaced ||
                    choice.row === "" ||
                    choice.column === ""
                  }
                  onClick={() =>
                    onPlace(
                      player.index,
                      line.index,
                      Number(choice.row),
                      Number(choice.column),
                    )
                  }
                >
                  {alreadyPlaced ? "Saved" : "Place"}
                </button>
              </div>
            );
          })}
        </div>
      )}
      <button className="button button-primary" disabled={busy} onClick={onFinish}>
        Score round
      </button>
    </section>
  );
}

function FinalScores({ players }: { players: PlayerState[] }) {
  const rankedPlayers = [...players].sort(
    (first, second) => second.score - first.score,
  );
  return (
    <section className="final-score-card">
      <p className="eyebrow">Game complete</p>
      <h2>Final scores</h2>
      <ol>
        {rankedPlayers.map((player) => (
          <li key={player.index}>
            <span>{player.name}</span>
            <b>{player.score}</b>
          </li>
        ))}
      </ol>
    </section>
  );
}

function ErrorBanner({ message }: { message: string }) {
  return (
    <div className="error-banner" role="alert">
      {message}
    </div>
  );
}

export default AzulTable;
