import { useEffect, useRef, useState } from "react";
import {
  ApiResponseError,
  createGame,
  getAiModels,
  getGame,
} from "./api";
import AzulTable from "./AzulTable";
import type { AiModelOption, GameState } from "./types";

type Screen = "home" | "setup" | "table";

function messageOf(error: unknown): string {
  return error instanceof Error ? error.message : "Something went wrong.";
}

function App() {
  const [screen, setScreen] = useState<Screen>("home");
  const [game, setGame] = useState<GameState | null>(null);
  const [playerCount, setPlayerCount] = useState(2);
  const [playerNames, setPlayerNames] = useState(["", "", "", ""]);
  const [playAi, setPlayAi] = useState(false);
  const [aiModels, setAiModels] = useState<AiModelOption[]>([]);
  const [opponentModel, setOpponentModel] = useState("");
  const [exactRound, setExactRound] = useState(false);
  const [loadingModels, setLoadingModels] = useState(false);
  const [simpleBoard, setSimpleBoard] = useState(true);
  const [manualFactorySetup, setManualFactorySetup] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const actionVersion = useRef(0);
  const selectedOpponent = aiModels.find(({ id }) => id === opponentModel);
  const needsOpponent = playAi && !selectedOpponent;
  const aiThinking = game?.aiThinking ?? false;

  useEffect(() => {
    getGame()
      .then((currentGame) => {
        setGame(currentGame);
        setScreen("table");
      })
      .catch((loadError: unknown) => {
        if (loadError instanceof ApiResponseError && loadError.status === 404) {
          return;
        }
        setError(messageOf(loadError));
      });
  }, []);

  useEffect(() => {
    if (screen !== "setup" || !playAi) {
      return;
    }
    let active = true;
    setLoadingModels(true);
    setAiModels([]);
    getAiModels()
      .then((models) => {
        if (active) {
          setAiModels(models);
          setOpponentModel((current) =>
            models.some(({ id }) => id === current) ? current : "",
          );
        }
      })
      .catch((loadError: unknown) => {
        if (active) {
          setError(messageOf(loadError));
        }
      })
      .finally(() => {
        if (active) {
          setLoadingModels(false);
        }
      });
    return () => {
      active = false;
    };
  }, [screen, playAi]);

  useEffect(() => {
    if (screen !== "table" || !aiThinking || busy) {
      return;
    }
    const version = actionVersion.current;
    const controller = new AbortController();
    const isCurrent = () => !controller.signal.aborted && version === actionVersion.current;
    let timer: ReturnType<typeof setTimeout>;
    let pollFailed = false;

    async function poll() {
      try {
        const state = await getGame(controller.signal);
        if (!isCurrent()) {
          return;
        }
        setGame(state);
        if (pollFailed) {
          setError("");
          pollFailed = false;
        }
        if (!state.aiThinking) {
          return;
        }
      } catch (pollError: unknown) {
        if (!isCurrent()) {
          return;
        }
        pollFailed = true;
        setError(messageOf(pollError));
      }
      timer = setTimeout(() => void poll(), 400);
    }

    timer = setTimeout(() => void poll(), 400);
    return () => {
      controller.abort();
      clearTimeout(timer);
    };
  }, [screen, aiThinking, busy]);

  async function perform(action: () => Promise<GameState>): Promise<boolean> {
    actionVersion.current++;
    setBusy(true);
    setError("");
    try {
      setGame(await action());
      return true;
    } catch (actionError: unknown) {
      setError(messageOf(actionError));
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function startGame() {
    const names = playerNames.slice(0, playAi ? 1 : playerCount).map((name) => name.trim());
    if (names.some((name) => name.length === 0)) {
      setError(playAi ? "Enter your name." : "Enter a name for every player.");
      return;
    }
    actionVersion.current++;
    setBusy(true);
    setError("");
    try {
      setGame(await createGame(
        names,
        playAi || simpleBoard,
        manualFactorySetup,
        playAi ? opponentModel : undefined,
        playAi && selectedOpponent?.supportsRoundSearch && exactRound ? "round" : undefined,
      ));
      setScreen("table");
    } catch (startError: unknown) {
      setError(messageOf(startError));
    } finally {
      setBusy(false);
    }
  }

  if (screen === "home") {
    return (
      <main className="landing-screen">
        <section className="landing-card">
          <div className="azul-mark" aria-hidden="true">
            <span />
            <span />
            <span />
            <span />
            <span />
          </div>
          <p className="eyebrow">A game for your table</p>
          <h1>Azul</h1>
          <p className="landing-copy">
            Gather around. Draft from the factories and build a wall worth
            remembering.
          </p>
          {error && <ErrorBanner message={error} />}
          <button
            className="button button-primary button-large"
            onClick={() => {
              setError("");
              setScreen("setup");
            }}
          >
            Start a game
          </button>
          {game && (
            <button
              className="button button-quiet"
              onClick={() => setScreen("table")}
            >
              Return to the table
            </button>
          )}
        </section>
      </main>
    );
  }

  if (screen === "setup") {
    return (
      <main className="setup-screen">
        <button className="back-link" disabled={busy} onClick={() => setScreen("home")}>
          <span aria-hidden="true">←</span> Back
        </button>
        <section className="setup-card">
          <p className="eyebrow">Before the first round</p>
          <h1>Set up your game</h1>
          {error && <ErrorBanner message={error} />}
          <label className="setup-field" htmlFor="game-mode">
            Game mode
            <select
              disabled={busy}
              id="game-mode"
              value={playAi ? "ai" : "local"}
              onChange={(event) => {
                setError("");
                setPlayAi(event.target.value === "ai");
              }}
            >
              <option value="local">Local pass-and-play</option>
              <option value="ai">Play against AI</option>
            </select>
          </label>
          {!playAi && (
            <label className="setup-field" htmlFor="player-count">
              Players
              <select
                id="player-count"
                value={playerCount}
                onChange={(event) => setPlayerCount(Number(event.target.value))}
              >
                {[2, 3, 4].map((count) => (
                  <option key={count} value={count}>
                    {count} players
                  </option>
                ))}
              </select>
            </label>
          )}

          <div className="name-fields">
            {playerNames.slice(0, playAi ? 1 : playerCount).map((name, index) => (
              <label className="setup-field" key={index}>
                {playAi ? "Your name" : `Player ${index + 1}`}
                <input
                  autoComplete="off"
                  maxLength={40}
                  onChange={(event) => {
                    const nextNames = [...playerNames];
                    nextNames[index] = event.target.value;
                    setPlayerNames(nextNames);
                  }}
                  placeholder="Name"
                  value={name}
                />
              </label>
            ))}
            {playAi && (
              <label className="setup-field" htmlFor="opponent-model">
                Opponent model
                <select
                  aria-describedby="ai-wall-style"
                  disabled={busy || loadingModels || aiModels.length === 0}
                  id="opponent-model"
                  onChange={(event) => {
                    setOpponentModel(event.target.value);
                    setExactRound(false);
                  }}
                  value={opponentModel}
                >
                  <option value="">
                    {loadingModels ? "Loading models…" : "Choose a model"}
                  </option>
                  {aiModels.map(({ id, label }) => (
                    <option key={id} value={id}>{label}</option>
                  ))}
                </select>
                <small id="ai-wall-style">AI games use the classic Azul wall.</small>
              </label>
            )}
            {playAi && selectedOpponent?.supportsRoundSearch && (
              <fieldset className="board-options factory-setup-option">
                <legend>Search depth</legend>
                <label>
                  <input
                    checked={exactRound}
                    disabled={busy}
                    onChange={(event) => setExactRound(event.target.checked)}
                    type="checkbox"
                  />
                  <span>
                    <strong>Exact round search</strong>
                    <small>Searches to the last draft. Opening moves can take much longer.</small>
                  </span>
                </label>
              </fieldset>
            )}
          </div>

          {!playAi && (
            <fieldset className="board-options">
              <legend>Wall style</legend>
              <label>
                <input
                  checked={simpleBoard}
                  name="board-style"
                  onChange={() => setSimpleBoard(true)}
                  type="radio"
                />
                Classic Azul wall
              </label>
              <label>
                <input
                  checked={!simpleBoard}
                  name="board-style"
                  onChange={() => setSimpleBoard(false)}
                  type="radio"
                />
                Open placement
              </label>
            </fieldset>
          )}
          <fieldset className="board-options factory-setup-option">
            <legend>Factory setup</legend>
            <label>
              <input
                checked={manualFactorySetup}
                onChange={(event) => setManualFactorySetup(event.target.checked)}
                type="checkbox"
              />
              <span>
                <strong>Choose factory tiles manually</strong>
                <small>
                  Choose colors before the first round and after each round.
                  Each click fills the next available factory.
                </small>
              </span>
            </label>
          </fieldset>
          <button
            className="button button-primary"
            disabled={busy || needsOpponent}
            onClick={() => void startGame()}
          >
            {busy ? "Setting the table…" : "Take your seats"}
          </button>
        </section>
      </main>
    );
  }

  if (!game) {
    return (
      <main className="setup-screen">
        <ErrorBanner message="No active game was found. Start a new game." />
        <button className="button button-primary" onClick={() => setScreen("setup")}>
          Set up a game
        </button>
      </main>
    );
  }

  return (
    <AzulTable
      busy={busy}
      error={error || game.aiSearchError || ""}
      game={game}
      onBackHome={() => {
        actionVersion.current++;
        setError("");
        setScreen("home");
      }}
      onErrorClear={() => setError("")}
      perform={perform}
    />
  );
}

function ErrorBanner({ message }: { message: string }) {
  return (
    <div className="error-banner" role="alert">
      {message}
    </div>
  );
}

export default App;
