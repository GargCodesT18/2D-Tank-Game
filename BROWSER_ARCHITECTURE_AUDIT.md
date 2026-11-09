# Architecture audit · browser release 2.0

Inspected 2026-11-09: Maven configuration, production component boundaries, existing regression tests, v1.3 gameplay implementation and historical verification records. At the time of that implementation audit, the directory had no Git metadata and changes were made in place without commits. Earlier desktop source was retained; the [six-player implementation history](SIX_PLAYER_IMPLEMENTATION.md) documents its architecture. Historical internal reports and release images are retained locally and are intentionally excluded from Git.

The original JavaFX Canvas/screens, TCP sockets and `tankarena://` links cannot execute in modern browsers. Existing `GameWorld`, models, maps, AI/navigation, swept projectiles, damage, regeneration and statistics already implement the gameplay. The release preserves their rules and balance.

`WebServerMain` starts embedded Jetty and serves an asset allowlist, catalog, health and `/ws`. `WebArenaService` owns browser capabilities, rooms, stable slots and a serialized 30 Hz simulation. Existing `GameWorld` remains authoritative. Snapshots broadcast at 15 Hz; plain JavaScript interpolates Canvas rendering through `requestAnimationFrame`. HTML handles menus, lobbies, settings and reports. Canvas draws tanks, maps, supplies, particles and minimap.

Legacy JavaFX/TCP entry points remain available separately. `GameWorld` adds read-only bullet/pickup accessors. JavaFX types remain library dependencies, but the web entry point never starts a toolkit or desktop window. Browser JSON replaces legacy nonfinite wall-health values with a finite sentinel. Java supplies map/spawn geometry and class statistics rather than duplicating gameplay data in JavaScript.

Solo supports 1–5 bots and three difficulty levels; multiplayer supports 2–6 humans. Rooms have bounded idle/lifetime limits and matches time out after ten simulation minutes. Recovery preserves a seat for 45 seconds; restarts discard in-memory rooms. Only one instance is supported. Simulation faults close rooms and stop the process for a host restart; fault injection is confined to test reflection, with no production debug API.

One executable Java JAR contains frontend/dependencies. No database, account service, frontend framework, peer-to-peer transport or Dockerfile was introduced. Render is the selected host. Because it lacks native Java, a custom native Node bootstrap installs checksum-verified pinned Java/Maven tools, then Java runs the game. Linux bootstrap execution and public deployment remain external verification gates.

Code review covered permissions, phase transitions, capability leaks, stale input/replay, output queues, callbacks, shutdown and packaging. Tests found and fixed strict JSON exception handling, incomplete rejected-upgrade callbacks and endpoint visibility. A JDK test-cleanup close race was corrected without disabling assertions/tests. Legacy TLS test executable suffixes now follow the current OS for Linux builds.

Evidence: the release verification recorded 129 passing Maven tests, including 31 browser backend cases; both Chrome and Edge passed 15 end-to-end checks. See the [verification summary](BROWSER_RELEASE_CHECKLIST.md#verification-summary) and [release checklist](BROWSER_RELEASE_CHECKLIST.md). Detailed internal reports and generated evidence are intentionally excluded from Git. Local passes do not establish public deployment acceptance.

## Security and privacy

The Java server validates actions, owns gameplay state and binds each player identity to its connection. The browser protocol uses bounded JSON, increasing command sequence numbers, match epochs, owner permissions and expiring invitation/recovery capabilities. Exact Origin/Host checks restrict WebSocket access to the configured deployment origin. Input expiry, rate limits and bounded output queues limit stale controls and per-connection resource use.

Invitations use a URL fragment that the frontend clears; recovery credentials stay in the tab's session storage. The application does not use peer-to-peer connections or include player network addresses in game state. Hosting infrastructure still processes transport addresses. HTTPS/WSS depends on the actual hosting proxy and must be verified after deployment. These safeguards do not establish a general security guarantee; see the [remaining release gates](BROWSER_RELEASE_CHECKLIST.md) and [deployment checks](DEPLOYMENT.md#public-verification--friend-test).
