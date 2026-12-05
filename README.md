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

## Verify

```powershell
mvn test
npm --prefix frontend run build
```
