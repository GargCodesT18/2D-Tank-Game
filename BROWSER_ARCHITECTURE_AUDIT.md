# Architecture audit · browser release 2.0

Inspected 2026-11-09: Maven configuration, production component boundaries, existing regression tests, v1.3 gameplay implementation and historical verification records. This directory has no Git metadata; changes were made in place without commits. Earlier desktop source, reports and release images were retained. The old README is copied to `DESKTOP_V1_3_README.md`.

The original JavaFX Canvas/screens, TCP sockets and `tankarena://` links cannot execute in modern browsers. Existing `GameWorld`, models, maps, AI/navigation, swept projectiles, damage, regeneration and statistics already implement the gameplay. The release preserves their rules and balance.

`WebServerMain` starts embedded Jetty and serves an asset allowlist, catalog, health and `/ws`. `WebArenaService` owns browser capabilities, rooms, stable slots and a serialized 30 Hz simulation. Existing `GameWorld` remains authoritative. Snapshots broadcast at 15 Hz; plain JavaScript interpolates Canvas rendering through `requestAnimationFrame`. HTML handles menus, lobbies, settings and reports. Canvas draws tanks, maps, supplies, particles and minimap.

Legacy JavaFX/TCP entry points remain available separately. `GameWorld` adds read-only bullet/pickup accessors. JavaFX types remain library dependencies, but the web entry point never starts a toolkit or desktop window. Browser JSON replaces legacy nonfinite wall-health values with a finite sentinel. Java supplies map/spawn geometry and class statistics rather than duplicating gameplay data in JavaScript.

Solo supports 1–5 bots and three difficulty levels; multiplayer supports 2–6 humans. Rooms have bounded idle/lifetime limits and matches time out after ten simulation minutes. Recovery preserves a seat for 45 seconds; restarts discard in-memory rooms. Only one instance is supported. Simulation faults close rooms and stop the process for a host restart; fault injection is confined to test reflection, with no production debug API.

One executable Java JAR contains frontend/dependencies. No database, account service, frontend framework, peer-to-peer transport or Dockerfile was introduced. Render is the selected host. Because it lacks native Java, a custom native Node bootstrap installs checksum-verified pinned Java/Maven tools, then Java runs the game. Linux bootstrap execution and public deployment remain external verification gates.

Code review covered permissions, phase transitions, capability leaks, stale input/replay, output queues, callbacks, shutdown and packaging. Tests found and fixed strict JSON exception handling, incomplete rejected-upgrade callbacks and endpoint visibility. A JDK test-cleanup close race was corrected without disabling assertions/tests. Legacy TLS test executable suffixes now follow the current OS for Linux builds.

Evidence: 129 Maven tests pass, including 31 browser backend cases; both Chrome and Edge passed 15 end-to-end checks. See `BROWSER_TEST_REPORT.md` and `BROWSER_RELEASE_CHECKLIST.md`. Local passes do not establish public deployment acceptance.
