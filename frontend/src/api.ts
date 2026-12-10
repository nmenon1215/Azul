import type { AiModelOption, Color, GameState, Tile } from "./types";

const apiBaseUrl = import.meta.env.VITE_API_BASE_URL ?? "";

export class ApiResponseError extends Error {
  constructor(
    message: string,
    readonly status: number,
  ) {
    super(message);
    this.name = "ApiResponseError";
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`${apiBaseUrl}${path}`, {
    ...init,
    headers: {
      ...(init?.body ? { "Content-Type": "application/json" } : {}),
      ...init?.headers,
    },
  });
  const text = await response.text();
  let body: unknown;
  if (text) {
    try {
      body = JSON.parse(text);
    } catch {
      body = undefined;
    }
  }
  if (!response.ok) {
    const message =
      typeof body === "object" && body !== null && "message" in body
        ? String(body.message)
        : `Request failed (${response.status})`;
    throw new ApiResponseError(message, response.status);
  }
  return body as T;
}

export function getGame(signal?: AbortSignal): Promise<GameState> {
  return request<GameState>("/api/game", { signal, cache: "no-store" });
}

export function getAiModels(): Promise<AiModelOption[]> {
  return request<AiModelOption[]>("/api/game/ai-models");
}

export function createGame(
  playerNames: string[],
  simpleBoard: boolean,
  manualFactorySetup: boolean,
  opponentModel?: string,
  aiSearch?: "round",
): Promise<GameState> {
  return request<GameState>("/api/game", {
    method: "POST",
    body: JSON.stringify({ playerNames, simpleBoard, manualFactorySetup, opponentModel, aiSearch }),
  });
}

export function draftFromFactory(
  factoryIndex: number,
  tile: Tile,
  patternLineIndex: number,
): Promise<GameState> {
  return request<GameState>("/api/game/actions/factory", {
    method: "POST",
    body: JSON.stringify({ factoryIndex, tile, patternLineIndex }),
  });
}

export function draftFromCenter(
  tile: Tile,
  patternLineIndex: number,
): Promise<GameState> {
  return request<GameState>("/api/game/actions/center", {
    method: "POST",
    body: JSON.stringify({ tile, patternLineIndex }),
  });
}

export function placeWallTile(
  playerIndex: number,
  patternLineIndex: number,
  row: number,
  column: number,
): Promise<GameState> {
  return request<GameState>("/api/game/actions/wall-placement", {
    method: "POST",
    body: JSON.stringify({ playerIndex, patternLineIndex, row, column }),
  });
}

export function finishRound(): Promise<GameState> {
  return request<GameState>("/api/game/actions/finish-round", { method: "POST" });
}

export function setManualFactories(factories: Color[][]): Promise<GameState> {
  return request<GameState>("/api/game/actions/factories/manual", {
    method: "POST",
    body: JSON.stringify({ factories }),
  });
}

export function undo(): Promise<GameState> {
  return request<GameState>("/api/game/actions/undo", { method: "POST" });
}
