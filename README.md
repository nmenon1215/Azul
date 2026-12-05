# Azul

This repository contains the Java Azul model and controller, a Spring Boot API,
and a React + TypeScript pass-and-play frontend.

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

Game setup can enable manual factory setup. Before the first round and after
later rounds are scored, click one of the five tile colors to place it into the
lowest-numbered factory with space. Undo removes the most recently placed tile;
complete setup when every available factory space has been filled. The selected
colors may differ from a randomized draw while respecting the remaining tile
supply.

## Train the Azul agent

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
