# Deploy Tank Arena on Render

## Fast setup

1. Upload the release package's `source/` contents to your own GitHub repository. Keep `pom.xml`, `render.yaml`, `src/` and `scripts/` at the repository root. Exclude local dependencies, verification profiles and private reports.
2. In Render choose **New → Blueprint**, connect that repository and select `render.yaml`. Review the paid 512 MB compute plan before creating the service. One instance is required; automatic deploys are disabled for demonstrations.
3. Deploy. The build installs verified Java/Maven tools and runs all Maven tests. Wait for readiness and a healthy `/health`.
4. Open the generated **https://YOUR-SERVICE.onrender.com** URL, create a private lobby and share its invitation. Friends need only Chrome/Edge.

For manual **New → Web Service** creation:

| Field | Exact value |
| --- | --- |
| Language/runtime | **Node** (tool bootstrap; Java runs the game) |
| Build command | `node scripts/render-build.mjs` |
| Start command | `bash scripts/render-start.sh` |
| Health check path | `/health` |
| Instances | `1` |
| Auto deploy | Off during demonstrations |
| `TANKARENA_MODE` | `production` |
| `TANKARENA_BEHIND_TLS_PROXY` | `true` |
| `TANKARENA_WEB_BIND` | `0.0.0.0` |

Leave `PORT` managed by Render. The start script defaults `TANKARENA_PUBLIC_URL` to `RENDER_EXTERNAL_URL`; no domain needs hardcoding. For a custom domain set `TANKARENA_PUBLIC_URL=https://your-domain.example` and use that single origin everywhere. Optional limits: `TANKARENA_MAX_CONNECTIONS=48`, `TANKARENA_MAX_ROOMS=8`.

## Custom no-Docker setup

Render's [native runtimes](https://render.com/docs/native-runtimes) do not include Java; the platform's standard JVM guidance uses Docker. Your requirements exclude Docker. The supplied custom Node bootstrap downloads Temurin JDK 17.0.21+9 and Maven 3.9.11, verifies archive checksums, extracts them into `.render-tools/` and runs `mvn -B verify`. Node does not serve or proxy gameplay; startup executes Java directly.

This is a **custom workaround**, not Render's standard Java runtime. JavaScript syntax and source were checked locally. **Linux bootstrap execution and the first Render deployment are NOT VERIFIED** in this Windows environment. If Render's environment/tool availability changes, inspect the failed build step; do not skip checksums or tests. Future JDK patches should be adopted deliberately.

Official sources checked 2026-11-09: [native runtimes](https://render.com/docs/native-runtimes), [environment variables](https://render.com/docs/environment-variables), [WebSockets](https://render.com/docs/websocket), [Blueprint fields](https://render.com/docs/blueprint-spec), [Free limitations](https://render.com/docs/free).

## Availability

Choose a paid always-on instance for the final demonstration. Free services can restart at any time and spin down after 15 idle minutes. Active inbound WebSocket messages count as traffic under Render's current policy, but free availability is not guaranteed. Do not substitute external keepalive tricks for an appropriate service plan.

Keep one instance: rooms and recovery tokens live in process memory. Restart/redeploy/sleep loses rooms. Avoid deployments during matches; do not enable autoscaling. No database or persistent disk is required.

Render terminates HTTPS/WSS and forwards HTTP to Java's host-provided port. The application uses same-origin WSS automatically. The proxy acknowledgement variable does not create TLS; the backend port must not be separately exposed publicly. Invitation URLs come from deployment configuration rather than request headers.

## Local build/run

```powershell
mvn -B verify
java '-Djava.awt.headless=true' -jar target/tank-arena-2.0.0.jar
```

Open **http://127.0.0.1:8080**. Use `verify` to preserve earlier release directories under `target/`; `clean` removes them.

## Public verification / friend test

1. Confirm the real HTTPS page loads and `/health` returns `ok`. Developer tools must show a `wss://` `/ws` request upgrading with status 101.
2. Create a lobby and share its invitation with five friends on other PCs, including a different network. Verify six connected slots, tank choices and readiness.
3. Start; all players move/aim/fire. Confirm peers agree on cover damage, pickups, health and eliminations. Test Industrial, Desert and Urban across matches.
4. Refresh within 45 seconds: same identity/health/match recovers without a duplicate slot. Disconnect over 45 seconds: slot removal, tank elimination and host migration occur as applicable.
5. Finish/replay and verify real report outcomes and fresh statistics/health/readiness. Inspect console/server logs without recording tokens. Record actual URL, deploy ID/date, browser/device/network versions and results in the [release checklist](BROWSER_RELEASE_CHECKLIST.md).

Optional automated tests against your own deployed service:

```text
node scripts/browser-check.mjs --browser chrome --url https://YOUR-SERVICE.onrender.com
node scripts/browser-check.mjs --browser edge --url https://YOUR-SERVICE.onrender.com
```

These create real temporary rooms and run from one machine; different-network friend testing is still needed.

## Troubleshooting

| Symptom | Action |
| --- | --- |
| Render runs npm start | Set the exact commands above or use the blueprint. |
| Tool download/checksum fails | Inspect official download availability and build logs. Retain checksum validation. |
| Maven test fails | Read/fix the first failure; keep tests enabled. Linux execution remains unverified here. |
| Missing .render-tools/jdk/bin/java | Verify bootstrap completed and build-created tools are present at runtime. |
| 403 page/WebSocket | Host/Origin must match the configured public URL; check custom-domain aliases. |
| Upgrade or mixed-content failure | Use HTTPS/WSS and Web Service, not Static Site. |
| Invalid invitation | Links expire after 30 minutes; replacement revokes the older link. Joining requires lobby phase. |
| Disconnected seat occupies a slot | Recovery reserves it for 45 seconds; Leave frees it immediately. |
| Rooms disappear | Service restarted/deployed/slept; create a new lobby. |
| Solo recovered paused | Open Options/Escape and close it to resume. |

No Render account was accessed and no public URL was deployed/tested. Public HTTPS/WSS, Linux bootstrap and cross-network play remain explicit acceptance gates.
