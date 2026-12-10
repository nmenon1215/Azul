# Azul

This repository contains the Java Azul model and controller, a Spring Boot API,
and a React + TypeScript frontend for local pass-and-play and AI matches.

## Run locally

Use Java 17 or newer and Maven for the backend. In one terminal, from the
repository root:

```powershell
mvn spring-boot:run
```

In another terminal:

```powershell
npm --prefix frontend install
npm --prefix frontend run dev
```

Open the Vite URL printed in the frontend terminal. The backend listens on
`http://localhost:8080`; Vite proxies `/api` to that address during development.
Set `VITE_API_PROXY_TARGET` to use a different local API port, or
`VITE_API_BASE_URL` when serving a production frontend from a different origin.

The backend keeps one active game in memory. Starting a new game replaces it.
The table view supports 2–4 local players, both board variants, and repeatable
undo during the current process.

To play the AI, select **Start a game**, set **Game mode** to **Play against AI**,
then choose an **Opponent model**. AI matches use the classic two-player wall.
The AI drafts automatically, including when it starts the next round. Undo
rewinds your action and any AI move it triggered.

The model picker includes the checkpoints in `models/` and **Uniform MCTS**,
which uses tree search without a trained checkpoint. Save new checkpoints in
their own subdirectory under `models/` to make them available in setup.

Game setup can enable manual factory setup. Before the first round and after
later rounds are scored, click one of the five tile colors to place it into the
lowest-numbered factory with space. Undo removes the most recently placed tile;
complete setup when every available factory space has been filled. The selected
colors may differ from a randomized draw while respecting the remaining tile
supply.

The table shows live points from completed pattern lines and the projected
score after the floor penalty. Open an opponent's board to see the bonuses
included in their score and the tiles in their unfinished lines. While drafting,
the table flags a final round as soon as the completed lines would finish a wall row.

`ROAzulModel.getRoundProjection()` exposes these signals for evaluation. On
the classic wall, `minimumRoundsRemaining` counts how many more wall tiles the
closest row needs after projecting the lines already full. Each additional tile
in that row requires another round's placement. A value of zero means the
current placements will end the game or it has already ended. Open placement
can put multiple tiles into a single wall row in a round, so it has no round
estimate while more placements are needed. Its scores and end condition use
the current planned or automatic wall placements.

## Train the Azul agent

### Paper-inspired NNUE with self-play

Start the baseline run from the repository root:

```powershell
mvn compile exec:java "-Dexec.mainClass=AI.AzulTrain" "-Dexec.args=nnue-paper models/paper-baseline 3 128 2 42 baseline"
```

After the output directory, the optional arguments are training rounds, self-play
games per round, search depth in drafts, random seed, and architecture. They
default to `3 128 2 42 baseline`. Use a fresh or empty output directory for each
run. Under `models/`, the saved checkpoint appears in the opponent picker.

The command first benchmarks its starting projection evaluator against the
included `nnue` and `my-nnue` checkpoints over 10 seat-swapped seed pairs each.
It then generates every training game through self-play. Both seats use the same
evaluator with occasional random drafts for variety. Whole games are reserved
for validation, and automated matches against the previous evaluator and other
candidates determine each round's winner. The winner teaches the next round. A
final tournament among the round winners determines the saved `azul-nnue.bin`.
`training.log` records the validation losses, seed ranges, and match results.
You can play the saved model whenever you like. Human games are optional and
have no role in training or checkpoint selection.

The baseline uses a `128 × 16 × 16 × 1` network with a sparse incremental first
layer, ReLU hidden layers, and a tanh value output. It reconstructs the paper's
method using Java game-state features, floating-point weights, and fixed search
depths with a single semirandom factory refill at a round boundary. The trainer
fits a blend of final outcomes and score margins. Research matches use completed
wall rows to break points ties. The paper's heuristics 350 was trained using its
authors' data and search engine. See the [thesis, §§5.3.3, 7.8, and 8.1–8.2](https://jakubkowalski.tech/Supervising/Rzepecki2025ImplementingSuperhuman.pdf#page=79).

Once the baseline is ready, start the `wide` (`128 × 32 × 16 × 1`) and `compact`
(`64 × 32 × 16 × 1`) runs. Using the same seed and settings gives all three the
same first-round self-play data and training budget.

```powershell
mvn compile exec:java "-Dexec.mainClass=AI.AzulTrain" "-Dexec.args=nnue-paper models/paper-wide 3 128 2 42 wide"
mvn compile exec:java "-Dexec.mainClass=AI.AzulTrain" "-Dexec.args=nnue-paper models/paper-compact 3 128 2 42 compact"
mvn compile exec:java "-Dexec.mainClass=AI.AzulTournament" "-Dexec.args=round-robin 100 100 1000042 2 models/paper-baseline models/paper-wide models/paper-compact"
```

Set `$azulWinner` to the winning directory from the round robin. Run the final
benchmark on a separate seed range. Each opponent plays 200 games at 100
simulations per move for Uniform MCTS or depth 2 for alpha-beta. The output
reports wins, losses, draws, match score (half a point per draw), and average
move time. `paper-heuristic` uses the starting projection evaluator with the
same search as the trained model. If you change the training seed or budget,
use benchmark seeds outside the range recorded in `training.log`.

```powershell
$azulWinner = 'models/paper-baseline'
foreach ($azulOpponent in 'models/nnue', 'models/my-nnue', 'paper-heuristic', 'uniform') {
  mvn compile exec:java "-Dexec.mainClass=AI.AzulTournament" "-Dexec.args=$azulWinner $azulOpponent 100 100 2000042 2"
}
```

#### Exact round search

Use `round` in the search depth slot for either NNUE trainer. The search follows
each position through its last draft of the current round. Paper NNUE evaluates
the scored result using its deterministic factory refill, then stops before the
next draft. Opening searches can take much longer than the final drafts, so try
a single seat-swapped seed before committing to a training run.

```powershell
mvn compile exec:java "-Dexec.mainClass=AI.AzulTournament" "-Dexec.args=round:models/paper-wide models/paper-wide 1 100 3000042 2"
mvn compile exec:java "-Dexec.mainClass=AI.AzulTrain" "-Dexec.args=nnue-paper models/paper-wide-round 3 128 round 42 wide"
```

In a tournament, `round:` applies only to the named agent. In web play, select
an NNUE opponent and enable **Exact round search**. The table shows when the AI
is thinking, and you can undo the triggering move or leave the table while the
search runs.

### NNUE with alpha-beta search

Train a value network for classic two-player Azul with:

```powershell
mvn compile exec:java "-Dexec.mainClass=AI.AzulTrain" "-Dexec.args=nnue models/my-nnue 2 10 2 42"
```

After the output directory, the optional arguments are training batches, games
per batch, search depth in drafts, and random seed. The defaults are `2 10 2 42`.
Self-play uses alpha-beta with occasional random legal drafts. It learns from
final outcomes and score margins from both players' perspectives and trains
on a rolling window of recent batches. Each run starts from the projection
heuristic and saves `azul-nnue.bin` after every batch. The saved network weights
its learned correction conservatively against the projection heuristic.
Choose a directory under `models/` to use that checkpoint in the opponent picker.
The included `nnue` checkpoint was trained with `10 30 2 42`.

The evaluator reads the minimum rounds remaining and the final-round flag after
each draft. It also reads both players' live score, earned bonuses, floor penalty,
and tiles left in unfinished pattern lines. A child search position updates the
network's first layer using its feature changes. Alpha-beta searches the visible
drafts through the current round and uses the projected score to resolve a game
that ends there. NNUE training and play use Java without a native runtime.

To compare an NNUE checkpoint against uniform MCTS on ten fresh seeds with
seats swapped, run:

```powershell
mvn compile exec:java "-Dexec.mainClass=AI.AzulTournament" "-Dexec.args=models/my-nnue uniform 10 100 1000 2"
```

The tournament accepts either type of checkpoint directory. The optional sixth
argument sets the NNUE search depth and defaults to `2`. Use `heuristic` as an
opponent to compare a trained model with its starting evaluator at the same
search depth.

### Policy/value network with MCTS

The `AI` package contains a standard 2-player policy/value agent. It encodes
factories, center, both boards, the bag and bowl color counts, then combines a
DJL network with pure-Java PUCT MCTS. Search samples factory refills from the
simulator's bag counts and masks illegal draft-and-placement actions. The
network receives tile counts and starting-player information. Self-play learns
from MCTS visit distributions and final game outcomes.

Train and save a model with:

```powershell
mvn compile exec:java "-Dexec.mainClass=AI.AzulTrain" "-Dexec.args=models/azul 2 10 100 42"
```

The arguments are model output directory, training batches, games per batch,
simulations per move, and random seed. Defaults for omitted optional values are
2 batches, 10 games, 100 simulations, and seed 42. DJL uses its PyTorch backend;
the first run may download native runtime libraries.

Evaluate a saved model against uniform-prior MCTS with:

```powershell
mvn compile exec:java "-Dexec.mainClass=AI.AzulTournament" "-Dexec.args=models/azul uniform 10 100 42"
```

Both agent arguments accept a model directory or `uniform`. The optional
arguments are the number of seed pairs, simulations per move, and first seed.
They default to 10, 100, and 42. Each seed is played twice with seats swapped,
and the command reports wins and draws.

The current encoder uses 420 features. Checkpoints from the earlier 419-feature
encoder need to be retrained.

## Verify

```powershell
mvn test
mvn test "-Dazul.djl.integration=true"
npm --prefix frontend run build
```

The integration flag enables the DJL training, save, reload, and inference test.
