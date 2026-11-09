# Assets and dependencies

## Browser release 2.0

The browser frontend adds original HTML/CSS, Canvas tank/map artwork, bounded combat particles, a project SVG favicon and short Web Audio oscillator effects. It loads no external artwork, fonts, samples, advertisements or analytics. The existing Java artwork/audio and earlier release images are preserved; the browser draws its own presentation around the same authoritative Java models.

Added runtime libraries: Eclipse Jetty 12.0.40 (Apache 2.0 / EPL 2.0 dual licensing), Gson 2.13.2 (Apache 2.0), SLF4J API 2.0.17 (MIT), and Error Prone annotations 2.41.0 (Apache 2.0, transitively from Gson). Maven's dependency tree records exact transitive versions. OpenJFX remains required by the existing model/rendering types even though the browser server never starts a toolkit. See the upstream projects' license notices before redistributing binaries. The shaded JAR does not bundle a Java runtime; hosting supplies a patched Java 17 JDK/JRE.

The executable JAR starts `WebServerMain`. It serves only its browser asset allowlist, catalog and health endpoint; it does not serve repository documents, source code, private archives or verification profiles. The tracked [verification summary](BROWSER_RELEASE_CHECKLIST.md#verification-summary) records the dependency-audit outcome; detailed internal reports are intentionally excluded from Git.

## Preserved desktop releases

The six-player upgrade adds no downloaded artwork, fonts, music or sound effects. Map terrain, cover, cards, tank identity colors and minimap markings are drawn by repository Java/JavaFX code. System fonts are requested by CSS.

The gameplay-polish update replaces the five WAV files under `src/main/resources/audio` with original project synthesis, reproducible using `src/test/java/com/tankarena/AudioAssetGenerator.java`. It generates cannon, impact, explosion, click and a 12-second ambient music loop using Java Sound PCM output, oscillators and seeded noise. No recordings, samples or third-party melodies were used. The earlier WAV files are preserved privately under `.security-evidence/pre-polish-audio/` and are excluded from distribution.

Original visual inventory: `TankArtwork.java` authors cached hull/turret armor, treads, class details, shading and identity liveries; `BattlefieldArtwork.java` authors periodic terrain textures, stone/concrete, containers, wooden crates, rubble, foliage and road markings; `CombatEffects.java` authors pooled particles, cached effect sprites, tracks and damage text. All are repository Java/JavaFX artwork created for Tank Arena. No commercial-game asset was extracted, and no external reference image was bundled. The described reference images were not present in this attachment; the written direction guided the original artwork. These new assets follow the project's chosen licensing terms; no new third-party attribution requirement is introduced. System fonts remain OS-provided and are not redistributed.

The v1.3 update adds original warehouse roofs, desert outposts/rock surfaces, ruined-building roofs, regeneration particles and results emblems in the existing Java artwork code and `MatchResultsView.java`. It adds three original local WAV cues (`victory.wav`, `defeat.wav`, `draw.wav`) synthesized by the same project authoring tool from oscillators and envelopes. `AudioAssetGenerator --results-only` regenerates those three cues without replacing the earlier five. All eight WAV assets are project synthesis with no external samples or melodies. Source/author: Tank Arena repository artwork and synthesis code; license: the project's chosen terms for original code/assets; third-party attribution: none for these additions. Existing dependency notices still apply.

Runtime dependency: OpenJFX 17.0.21 (`javafx-controls`, with base and graphics), GPL v2 with the Classpath Exception. Preserve its bundled license/legal notices when distributing a runtime. Java 17 runtime licensing depends on the JDK distribution chosen for packaging.

Test dependency: JUnit Jupiter 5.13.2, Eclipse Public License 2.0. JUnit and Maven build plugins are not included by the runtime-only packaging script.

The Windows packaging script builds a directory application image with a bundled runtime. It does not claim a signed or tested MSI/EXE installer, and does not require WiX for the app-image target.
