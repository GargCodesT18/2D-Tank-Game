# Final browser release checklist · 2026-11-09

**Local implemented release: PASS. Full public acceptance: NOT VERIFIED until Render deployment and friend testing.**

| Acceptance / deliverable | Status | Evidence / action |
| --- | --- | --- |
| Integrated Canvas frontend / authoritative Java backend | PASS | Packaged JAR and real Chrome/Edge play |
| Four tanks, six maps, AI/collision/pickups/regeneration/stats | PASS | Existing regression suites and Java-world browser play |
| Private lobby and expiring, rotatable random invitations | PASS | Backend and browser tests |
| Six-player start and synchronized movement | PASS | Real socket integration and six isolated browser sessions |
| Readiness, permissions, leave and host migration | PASS | Automated tests |
| Refresh/reconnect and seat expiry | PASS | Backend and actual browsers |
| Victory, defeat, draw, timeout and replay | PASS | Java scenarios and real browser combat/replay |
| Pause/settings/controls/resizing/effects | PASS | Both browsers; three viewport sizes |
| Input forgery/replay/origin/payload/rate protections | PASS | Automated security cases |
| No player addresses/recovery credentials in state | PASS | Wire assertions and source review |
| All Maven regressions | PASS | 129 tests, none failed/skipped |
| Browser console/network checks | PASS | Zero errors in both runs |
| Dependency known-vulnerability check | PASS | OSV returned no findings for 23 coordinates at audit time |
| Source secret/privacy heuristic | PASS | Three findings reviewed as test fixtures |
| Simulation fault stops process for restart | PASS | Fault-injection integration test |
| Existing desktop artifacts preserved | PASS | Source and release directories retained |
| README, architecture, security, tests, deployment docs | PASS | Root Markdown deliverables |
| Render scripts/configuration prepared | PASS | `render.yaml`, checksum-verified bootstrap, start script |
| Render Linux build and Blueprint deployment | NOT VERIFIED | First owner deployment required |
| Actual public HTTPS/WSS URL | NOT VERIFIED | No hosting account/URL supplied |
| Friends on other PCs/networks | NOT VERIFIED | Execute deployment guide friend test |
| Always-on host and canonical domain | NOT VERIFIED | Verify actual service settings |
| Long-duration stability/leak soak | NOT VERIFIED | Sustained hosted session required |
| Audio quality / physical devices | NOT VERIFIED | Manual demonstration-PC checks |

Target: **Render Web Service**, one instance. Custom no-Docker Node bootstrap provisions Java because Render does not supply a native Java runtime. First hosted build is an explicit gate.

After external verification record the actual URL, Render deploy ID/date, device/browser versions, networks and six-player results here. All are currently **NOT PROVIDED / NOT VERIFIED**.
