export type Tile = "BLUE" | "YELLOW" | "RED" | "BLACK" | "ICE" | "MARKER";
export type Color = Exclude<Tile, "MARKER">;

export interface AiModelOption {
  id: string;
  label: string;
  supportsRoundSearch: boolean;
}

export interface AiMove {
  factoryIndex: number | null;
  tile: Color;
  patternLineIndex: number;
}

export interface FactoryState {
  index: number;
  tiles: Partial<Record<Tile, number>>;
}

export interface PatternLineState {
  index: number;
  capacity: number;
  count: number;
  tile: Tile | null;
  full: boolean;
  plannedRow: number | null;
  plannedColumn: number | null;
}

export interface PlayerRoundProjection {
  scoreBeforeFloor: number;
  projectedScore: number;
  bonusPoints: number;
  floorPenalty: number;
  unfinishedPatternTiles: number;
  wallRowSpacesRemaining: number;
}

export interface PlayerState {
  index: number;
  name: string;
  aiModel: string | null;
  score: number;
  roundProjection: PlayerRoundProjection;
  wall: Tile[][];
  patternLines: PatternLineState[];
  floorTiles: Partial<Record<Tile, number>>;
  floorLineCount: number;
  floorPenalty: number;
}

export interface GameState {
  numPlayers: number;
  currentPlayerIndex: number;
  currentPlayerName: string;
  startingPlayerIndex: number;
  roundNumber: number;
  roundOver: boolean;
  gameOver: boolean;
  minimumRoundsRemaining: number | null;
  willEndThisRound: boolean;
  simpleBoard: boolean;
  manualFactorySetup: boolean;
  awaitingFactorySetup: boolean;
  numFactories: number;
  canUndo: boolean;
  factories: FactoryState[];
  center: Partial<Record<Tile, number>>;
  bag: Partial<Record<Tile, number>>;
  bowl: Partial<Record<Tile, number>>;
  players: PlayerState[];
  lastAiMove: AiMove | null;
  aiThinking: boolean;
  aiSearchError: string | null;
}
