import { useEffect, useState } from "react";
import {
  ApiResponseError,
  createGame,
  getGame,
} from "./api";
import AzulTable from "./AzulTable";
import type { GameState } from "./types";

type Screen = "home" | "setup" | "table";

function messageOf(error: unknown): string {
  return error instanceof Error ? error.message : "Something went wrong.";
}

function App() {
  const [screen, setScreen] = useState<Screen>("home");
  const [game, setGame] = useState<GameState | null>(null);
  const [playerCount, setPlayerCount] = useState(2);
  const [playerNames, setPlayerNames] = useState(["", "", "", ""]);
  const [simpleBoard, setSimpleBoard] = useState(true);
  const [manualFactorySetup, setManualFactorySetup] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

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

  async function perform(action: () => Promise<GameState>): Promise<boolean> {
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
    const names = playerNames.slice(0, playerCount).map((name) => name.trim());
    if (names.some((name) => name.length === 0)) {
      setError("Enter a name for every player.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      setGame(await createGame(names, simpleBoard, manualFactorySetup));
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
        <button className="back-link" onClick={() => setScreen("home")}>
          <span aria-hidden="true">←</span> Back
        </button>
        <section className="setup-card">
          <p className="eyebrow">Before the first round</p>
          <h1>Gather your players</h1>
          {error && <ErrorBanner message={error} />}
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

          <div className="name-fields">
            {playerNames.slice(0, playerCount).map((name, index) => (
              <label className="setup-field" key={index}>
                Player {index + 1}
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
          </div>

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
            disabled={busy}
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
      error={error}
      game={game}
      onBackHome={() => {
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
