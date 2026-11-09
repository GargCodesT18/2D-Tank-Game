# Tank Arena · Browser Release 2.0

**[Play Live — Tank Arena](https://tank-arena-c7jo.onrender.com)**

Tank Arena is deployed on **Render** and runs in a desktop browser with a Java 17 authoritative server. One Java application serves the HTML5 Canvas frontend and WebSocket multiplayer endpoint. Players need Chrome or Edge; they do not install Java, enter addresses, or configure ports.

The browser release reuses the existing Java `GameWorld`, tank statistics, AI/pathfinding, collision, pickups, regeneration, six arenas and combat statistics. The earlier JavaFX/TCP implementation is described in the [six-player implementation history](SIX_PLAYER_IMPLEMENTATION.md). Its desktop networking instructions do not apply to this browser release; use the [Render deployment guide](DEPLOYMENT.md) for public browser play. Historical desktop release images and internal reports are retained locally and are not included in Git.

## Deployment status

- **Render build:** successful.
- **Java browser server:** started successfully.
- **HTTPS application URL:** [available here](https://tank-arena-c7jo.onrender.com).
- **Pending verification:** browser gameplay on the deployed application and cross-network multiplayer, including six-player matches. Successful deployment alone does not verify complete gameplay or multiplayer behavior.

## Build and play locally

The developer/server needs a patched Java 17 JDK and Maven 3.9+. Players only need a browser.

```powershell
mvn -B verify
java '-Djava.awt.headless=true' -jar target/tank-arena-2.0.0.jar
```

Open **http://127.0.0.1:8080**. Use this exact local origin; origin validation intentionally rejects aliases. The packaged JAR includes frontend assets and runtime libraries. JavaFX remains a library dependency of the preserved simulation/model code, but the web entry point never starts a JavaFX toolkit or a desktop window.

PowerShell helper, with an optional explicit patched JDK:

```powershell
powershell -NoProfile -File scripts/run-web.ps1 -Build -JdkHome 'dependencies/security-tools/jdk/jdk-17.0.21+9'
```

Use `mvn verify` rather than `mvn clean` if you want to retain existing release images under `target/`. `clean` removes that directory. No Dockerfile, Node runtime, database or frontend build is required to run the game.

## Operations

- **Solo Skirmish:** choose one of four tank classes, six maps, 1–5 AI opponents and Easy/Normal/Hard tactics. Java runs the AI and simulation. Options pause solo; refresh recovers the same match.
- **Create Private Lobby:** share the generated invitation, choose an arena and tank, and ready up. The host starts with 2–6 connected, ready players.
- **Join a Lobby:** open an invitation or paste it into Join. Invitations expire after 30 minutes. Only the host generates replacement links; each replacement revokes the previous link.
- **Replay:** solo starts a fresh world with the same setup. The multiplayer host returns the squad to the lobby with readiness reset.
- **Disconnects:** release movement/fire immediately; reserve the seat for 45 seconds. Refresh or reconnect restores the same identity. After the grace period the player is removed, their living tank is eliminated and ownership migrates if necessary.

| Control | Action |
| --- | --- |
| W/A/S/D or arrow keys | Move |
| Mouse | Aim |
| Hold left mouse / Space | Fire |
| Escape | Pause/options; close options to resume solo |

Solo also pauses when the tab is hidden. Multiplayer continues during options, focus changes and disconnections. An eliminated player spectates. Battles end with victory, defeat or draw; the 10-minute limit produces a draw when there is no sole survivor. Health regenerates after 6 undamaged seconds at 3% maximum HP/second up to 70%; repair supplies can heal above the cap. Assault/Scout/Guardian/Sniper balance is unchanged.

## Public HTTPS deployment

Follow [DEPLOYMENT.md](DEPLOYMENT.md) for **Render**. `render.yaml` supplies one Web Service, a custom Java/Maven bootstrap, executable JAR startup and a health check. Choose the Node runtime and supplied commands; Java runs the game. The start script uses Render's public URL automatically. `.env.example` documents environment variables. `railway.json` is retained only as an alternative hosting configuration.

The application is now available at [https://tank-arena-c7jo.onrender.com](https://tank-arena-c7jo.onrender.com). The successful Render build and server startup establish deployment availability; browser gameplay and multiplayer across different networks still require verification on this deployment.

## Architecture and limits

`WebServerMain` → embedded Jetty HTTP/WebSocket server → `WebArenaService` room lifecycle → existing `GameWorld` simulation. Simulation ticks at 30 Hz and broadcasts snapshots at 15 Hz; Canvas interpolates rendering with `requestAnimationFrame`. Inputs contain movement/aim/fire only; damage, positions, projectiles, regeneration, pickups and scoring are calculated in Java.

The browser protocol uses strict bounded JSON, per-connection sequence numbers, match epochs, connection-bound identity and secure invitation/recovery capabilities. Invitation links use a URL fragment so the capability is absent from HTTP request URLs; the frontend clears the fragment. Recovery credentials stay in that tab's session storage. A single origin serves both HTTP and WebSockets, using WSS automatically on HTTPS. There are no peer-to-peer connections or player-address fields.

The service keeps rooms in memory: **one replica only**. A service restart/deploy discards active rooms and recovery tokens. Defaults support 8 concurrent rooms / 48 connections, not a commercial-scale workload. Lobbies/results expire after 30 idle minutes and all rooms have a four-hour lifetime. The server does not collect accounts, email, analytics, player IP logs or chat; hosting operators still process transport addresses. Do not share recovery credentials or upload browser profiles, private project reports or `.security-evidence/`.

## Verification and release evidence

```powershell
mvn -B verify
node --check src/main/resources/web/app.js
node scripts/browser-check.mjs --browser chrome --url http://127.0.0.1:8080
node scripts/browser-check.mjs --browser edge --url http://127.0.0.1:8080
mvn -B dependency:tree -DoutputFile=verification/browser/dependencies.txt
node scripts/dependency-audit.mjs
```

Browser checks require Node 22+, installed Chrome/Edge and a running game server. They launch isolated headless browser profiles, exercise real controls, six independent browser sessions and refresh recovery, inspect console errors, capture screenshots and save timing measurements. They do not prove public-network availability, physical-device input or audible sound quality. Windows tests require OS access to its secure entropy source; a restricted sandbox may fail token initialization. Keep `SecureRandom` enabled.

- [Verification summary](BROWSER_RELEASE_CHECKLIST.md#verification-summary)
- [Architecture, security and privacy](BROWSER_ARCHITECTURE_AUDIT.md#security-and-privacy)
- [Final release checklist](BROWSER_RELEASE_CHECKLIST.md)
- [Deployment and friend-testing guide](DEPLOYMENT.md)
- [Assets and dependency notices](ASSETS_AND_LICENSES.md)

Detailed internal reports, browser profiles and generated evidence are intentionally excluded from Git. The tracked checklist summarizes the recorded verification and the remaining public-deployment checks. Historical desktop PASS entries are not evidence of browser deployment.
