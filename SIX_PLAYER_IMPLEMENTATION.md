# Tank Arena: six-player implementation and verification

Date: 6 November 2026. Java 17 / JavaFX 17.0.12 / Maven / authoritative TCP simulation.

This is the historical desktop/TCP implementation record. For the current browser release, use the [README](README.md), [browser architecture](BROWSER_ARCHITECTURE_AUDIT.md) and [Render deployment guide](DEPLOYMENT.md). Paths under `verification/` and `target/` below describe local generated evidence or historical build outputs; these files are intentionally excluded from Git and are not repository download links.

## Source verification and baseline

Inspected the supplied audit, Maven configuration, application/navigation/layout code, screens and stylesheet, simulation/entities, audio, networking, rooms, tests and launch scripts. The source was the authority where the audit differed from implementation. Actual tank classes remain Assault, Scout, Guardian and Sniper.

Baseline `mvn -o package` and the original room/gameplay smoke checks passed. The repository directory has no Git metadata, so no commit or Git diff was produced. No user source was reset.

Confirmed defects/limits before implementation:

- Four-entry simulation/statistic arrays and four snapshot tank fields.
- Missing per-player statistics for players 3–4 in received snapshots.
- Match start compressed occupied slots, changing identities after a departure.
- Destroyed wall removal changed snapshot indices, potentially updating the wrong cover.
- Lobby state could precede join acknowledgement without a subsequent usable roster update.
- Disconnect handling could bypass the authoritative final state/winner.
- Variable simulation steps and synchronous socket writes on simulation/UI threads.
- Fixed 1000×620 simulation boundaries and no following multiplayer camera.
- Projectile tank collision bounds were oversized, and endpoint collision could skip thin cover.

## Implementation

### Rooms, identities and networking

`GameRoom`, `RoomManager`, `MultiplayerServer` and `MultiplayerClient` support six stable player IDs. Vacant slots remain vacant; a seventh player is rejected. Names are sanitized and length-limited. Tanks, readiness and host identity synchronize independently. Map changes reset readiness; tank changes reset that player's readiness. Only the current host can choose the map or start a fully ready match with at least two players.

Host privileges migrate in the lobby and during a match. Departures are reconciled by the simulation thread, preserving authoritative elimination, final snapshots and winners (including draw ID 0). Countdown generations prevent a cancelled countdown from starting a replacement lobby state. Joining and empty-room removal are coordinated under the room lock.

Simulation uses a fixed 1/30-second step with bounded scheduling recovery. Client inputs publish as an immutable frame. Bounded writer queues isolate socket writes from JavaFX and simulation threads; overloaded connections close rather than growing without limit. Commands are bounded to 512 characters before allocation can grow further. Heartbeats run every five seconds; server/client reads time out after 30/45 seconds respectively. Socket closure removes membership and empty rooms. Failed client socket-connect attempts close the socket.

High-frequency snapshots use an atomic latest-value reference. Reliable lifecycle events still follow the ordered TCP listener path. Complete snapshot validation precedes presentation mutation. Invalid/truncated packets and nonfinite state values are rejected without partially changing a world.

### Wire compatibility

Room codes, invitation syntax and existing room/control commands are preserved. `ROOM_STATE` entries append an optional sanitized name. `SET_NAME`, `PING` and `PONG` are small additional commands.

`START|arena|slot1|...|slot6` uses `NONE` for vacant slots. `STATE` retains delimiter-based serialization, extends the tank section to six slots, and appends independent statistics and spawn protection. Per-player statistics contain damage dealt/received, shots fired/hit, pickups, kills and destroyed cover. Existing aggregate statistics remain available. The new decoder also recognizes the older two- and four-slot snapshot shapes.

Deploy matching upgraded clients and servers for six-player games. Older clients cannot interpret the expanded six-slot `START`/`STATE` format. There is no claim of six-player interoperability with old binaries.

### Battlefield data and validation

| Map | World size | Layout |
| --- | --- | --- |
| Industrial Warzone | 1800×1200 | Container yards, concrete barriers, breakable supply stacks |
| Desert Outpost | 2000×1320 | Open lanes, rock formations, defensive structures |
| Urban Ruins | 1800×1320 | City blocks, intersections and alternate routes |

All maps supply six spawn coordinates. Original Training Grounds, Fortress and Crossfire geometry remains intact at 1000×620. Their first four spawn positions are retained, with two additional safe slots. The single-player garage continues to offer the original three maps.

`MapValidator` checks finite/consistent dimensions, wall bounds, tank clearance, spawn separation of at least 160 world units, two clear initial 60-unit routes per spawn, and connectivity to the central battlefield on a conservative tank-sized navigation grid. Destructible cover counts as blocked during validation. All six repository maps pass. Validation is enforced when choosing maps/starting rooms.

Power-up candidates are map-relative and checked against live collision geometry. Six-player arenas use spacious paired routes and central pickup access. A server-enforced 1.5-second spawn protection interval absorbs incoming shells; client rings display that state. These geometric checks do not replace competitive balance playtesting.

### Lobby, camera and HUD

The lobby has six identity-colored cards, names, tank classes, host/local tags, server readiness, vacant slots, actual service connection state, count, map selection and a geometry-based preview. It uses three columns on wider windows and two on smaller ones. The roster/map region scrolls while launch/readiness controls remain available.

`BattleCamera` provides smooth bounded following, uniform scaling, inverse aiming transforms and a 1000×620 logical viewport. The arena remains larger than the viewport. A fixed-resolution canvas is uniformly composed into the available window, avoiding the full-HD raster cost of a large drawing surface. Pointer position is reprojected after camera movement and resizing, including a stationary pointer. Rendering clips to the viewport and culls offscreen tanks/cover.

The full-map minimap shows cover, all surviving identities, the local tank and camera extent. The six-player HUD uses real health/status/kill counts. Eliminated players spectate surviving tanks. Results use the server's final winner and each player's real combat statistics. Tank hulls, turrets, bullets and indicators share identity colors. Snapshot transitions drive muzzle flashes, hit feedback and destruction effects.

### Single-player, preferences and packaging

Original single-player maps, tank statistics, AI parameters and controls remain available. Swept projectile collision fixes verified geometry defects without changing weapon speed, damage or cooldown values. Destroyed cover keeps stable serialization identity while remaining non-collidable.

Audio/music toggles, supported volume controls, fullscreen and reduced menu motion persist in a local properties file. Unavailable audio devices remain safe; volume sliders are disabled when gain control is unavailable. Clip acquisition failures release resources. Garage/settings content can scroll at smaller window sizes.

The Windows packaging script runs regression tests, collects only the three Windows JavaFX runtime jars, and uses Java 17 `jpackage`/`jlink` to create a directory application image. It retains the runtime's Java launcher for diagnostics and dedicated-server use. The build cache path is project-relative. See the tracked [assets and dependency notices](ASSETS_AND_LICENSES.md).

## Automated verification

The clean Maven build passes 24 JUnit tests with no failures, errors or skips. This includes the original room/invite/single-player smoke suites and parameterized cases for 2, 3, 4, 5 and 6 players.

Coverage includes:

- Room creation/joining, capacity rejection, names, tank/map/readiness synchronization and authorization.
- Movement, map boundaries, wall collisions, protected spawns, thin-cover/projectile collision and impact ordering.
- Independent damage, kills, shots, health and snapshot round trips for every slot.
- Real six-client TCP shooting, damage and elimination of player 6, with server kill credit.
- Vacant leading slots, slot reuse, host migration, cancelled/restarted countdowns, disconnect victory and empty-room cleanup.
- Oversized command connection closure, preset room registration, restart rejection and atomic malformed-snapshot rejection.
- Six-spawn map validation, invalid geometry, trapping/separation failures, and camera transforms at three resolutions.
- Settings persistence and corrupt numeric preferences; test temporary directories stay inside the workspace.

Tests use real loopback sockets and ephemeral ports for new networking cases. The original smoke suite retains its original dedicated test ports. Full internet/LAN latency and unreliable-network conditions were not reproduced.

## Measurements

Simulation benchmark: Windows 11, Java 17.0.12, 16 logical CPUs. Six players, all three maps, 3,000 warmup iterations and 12,000 measured iterations per map. Each measured iteration includes one simulation tick and snapshot encoding/decoding. Allocation figures include input creation, resets and warmup and are not retained heap sizes.

| Map | Mean | p95 | p99 | Maximum | Mean snapshot | Allocated per iteration |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Industrial Warzone | 0.071 ms | 0.111 ms | 0.161 ms | 3.921 ms | 1824 bytes | 61,337 bytes |
| Desert Outpost | 0.064 ms | 0.101 ms | 0.136 ms | 2.477 ms | 1590 bytes | 53,262 bytes |
| Urban Ruins | 0.115 ms | 0.188 ms | 0.247 ms | 4.755 ms | 1685 bytes | 56,504 bytes |

These are in-process simulation/serialization timings, not network round-trip latency or rendering FPS. Raw output: `verification/simulation-benchmark.txt`.

The desktop verifier runs a real six-client session and checks lobby cards, match HUD, three window sizes, final victory after guest disconnects and single-player navigation. Captures are under `verification/`. JavaFX selected its Direct3D pipeline on Intel UHD Graphics. The initial full-HD canvas run measured 31.2 animation pulses/second. After bounding canvas resolution, a subsequent source-runtime run measured 80.5 / 96.2 / 65.7 pulses/second at 900×600 / 1280×800 / 1920×1080. Its respective p95 frame intervals were 30.00 / 18.02 / 31.78 ms.

AnimationTimer pulse throughput is a client scheduling measurement, not a guarantee of displayed frames or input-to-display latency. There is remaining frame-time jitter; a uniformly paced 60 FPS is not claimed. Benchmark runs depend on driver behavior and concurrent desktop load. Raw desktop runs are retained in `verification/render-benchmark.txt`.

Final packaged-runtime verification used the release game jar and bundled runtime rather than the development classes. It passed the six-client lobby/match/victory flow, single-player navigation, screenshots at all three sizes and all three map overviews. Its measured pulse throughput was 142.6 / 111.5 / 126.1 pulses/second, with p95 intervals of 12.29 / 16.26 / 15.62 ms, respectively. The variation between runs reinforces the distinction between pulse throughput and guaranteed display pacing.

The actual packaged `TankArena.exe` was also launched separately. Its native window title was `Tank Arena | Command Center`; a normal window-close message produced exit code 0. The verifier follows the Windows jpackage launcher's child JVM process and can detect its window while the test starts hidden. Evidence: `verification/packaged-smoke.txt`. This verifies the directory application image on this machine, not an installer or other Windows systems.

## Build, run and package

From the repository root:

```powershell
mvn clean verify
mvn javafx:run
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1 -Benchmark -Desktop
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\package-windows.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\desktop-check.ps1 -Packaged
```

Packaged application: `target/dist/TankArena/TankArena.exe`. The complete `TankArena` directory must travel together. `target/tank-arena-1.0-SNAPSHOT.jar` is the ordinary Maven artifact. The image is not a signed installer.

For a shared service:

```powershell
powershell -NoProfile -File scripts\run.ps1 -Server -ServerPort 5050
powershell -NoProfile -File scripts\run.ps1 -ServerHostName game-server.example -ServerPort 5050
```

The default client auto-starts/connects to loopback. Remote players must use the same reachable service. Invitations contain a room code; they do not configure networking or NAT traversal. Host privilege migration is independent of server process ownership: leaving the hosting client's room/menu preserves its local service, while terminating the process hosting that service terminates its sessions. A dedicated server avoids that dependency.

## Remaining limits

- No signed MSI/EXE installer, installer upgrade/uninstall workflow, public-server deployment, NAT traversal or WAN stress test is claimed.
- Desktop automation and geometry validation do not establish competitive six-human balance or accessibility on every display/device. Hands-on playtesting, fullscreen transitions, long sessions and varied network conditions remain useful release checks.
- The broad cosmetic roadmap in the original attachment is not represented as a complete production-readiness certification. Optional smoke/decal/camera-shake/ricochet effects and configurable keybindings were not invented or exposed as inactive controls.
- Existing audio asset redistribution rights must be confirmed by the repository owner before distribution.
