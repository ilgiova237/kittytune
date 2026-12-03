# App Baseline and Startup Profiles

R8 minification and resource shrinking already run in release. This experiment
adds AndroidX profile generation for the existing Kotlin/Compose application.
It changes neither screens nor playback. It is not a native rewrite.

The producer module uses the profile plugin's nonMinifiedRelease build for
capture; benchmarkRelease inherits release's R8/resource settings. Both test
variants are non-debuggable/profileable, debug-signed, and use the separate
`com.alananasss.kittytune.benchmark` application ID. Only those variants contain
FixtureReceiver. Release retains its original application ID and signing.
The shared fixture source is registered in `AndroidSourceSet.kotlin`, as required
by AGP's built-in Kotlin. Before capture, the runner verifies that its class is
actually defined in the APK's DEX, alongside the manifest declaration.
The fixture manifest is registered after the profile plugin's `finalizeDsl`
callback, which otherwise replaces it with release's manifest. Neither fixture
source nor its manifest is attached to regular debug/release builds.

Setup uses an explicit ordered broadcast protected by `android.permission.DUMP`
(shell access). Its asynchronous worker commits preferences and the Room
transaction before returning `fixture-ready:<destination>:20:500`; errors return
a failure result with the cause. Setup has an eight-second coroutine limit and does
not open an Activity or depend on an accessibility marker. It runs before profile
collection and timing. It marks the current What's new edition and pet
announcement as seen through their app APIs, flushes those preference files,
and checks both predicates before acknowledging setup. These returning-user
journeys exclude one-time announcement sheets. UI waits in the real journeys
still assert rendered content and save a hierarchy/screenshot to the test output
directory on failure.

Capture and measurement use an offline guest account with 20 local playlists
and 500 synthetic track rows. No audio is played, and covers are empty. These
are reproducible CPU/UI scenarios, not measurements of network, decoding,
artwork loading, authentication or an established user's complete library.

Startup Profile capture includes only Home and Library startup. Navigation,
playlist details, back navigation and library scrolling are captured for ART
in the Baseline Profile, with includeInStartupProfile=false. Fixture setup and
Room inserts take place before collection, outside both profiles.

## Running

On Linux with the project Android SDK/NDK, Java 21 and a disposable API 35
emulator connected, run:

```sh
python3 -m unittest discover -s experiments/app-profiles -v
python3 experiments/app-profiles/run.py
```

The runner disables network on that emulator and clears only the benchmark
package. Do not run it against a daily-use device. The GitHub workflow starts
its own disposable emulator and also compiles Android/Wear and runs app JVM tests.

For generation alone, use `./gradlew :app:generateBaselineProfile` on a connected
API 33+ test device. Normal release builds do not need a device: generation is
explicit, with `automaticGenerationDuringBuild=false`. Generated source profiles
belong in `app/src/main/generated/baselineProfiles/`, and are intentionally allowed
by .gitignore. The first run must produce and validate those actual files before
they can be committed; this change does not invent profile rules by hand.

## Comparison and review gate

The runner generates profiles, validates their contents and binary size, builds
two optimized benchmark APKs and a regular release, and checks that the fixture
entry point is absent from release. It keeps all raw traces, profiles, APK hashes,
device properties, JUnit output, per-run metric arrays and dumpsys PSS snapshots.

Three rounds rotate these conditions to balance execution order:

| Condition | App Startup Profile input | ART compilation |
| --- | --- | --- |
| no-startup-none | removed for this build only | CompilationMode.None |
| no-startup-baseline | removed for this build only | Partial, Require, no warmup compilation |
| startup-baseline | present | Partial, Require, no warmup compilation |

The first comparison uses the same APK to isolate the effect of Baseline
compilation. The second isolates the additional app Startup Profile input
while preserving the same Baseline rules and build configuration. Library
profiles remain enabled in every build. These are exploratory comparisons
against uncompiled code, not a claim about a fully warmed-up user's device.

Each condition measures five cold Home starts, five cold Library starts, five
warm Library starts and five navigation/scrolling iterations. Cold means a new
process; fixture setup already touched files. No filesystem-cold claim is made.
StartupTimingMetric reports TTID: the existing app does not signal fully drawn,
so these results must not be presented as TTFD. UI assertions wait for the fixture
playlist/track on Library/detail paths; Home capture waits for its navigation shell.

Frame timing and RSS/heap counters are retained. A separate memory scenario
captures three fresh processes after the same navigation and a three-second
quiet period, preserving raw TOTAL PSS reports. There is no forced-GC memory
claim. Summaries retain raw samples, medians and nearest-rank p95 per round;
inspect variance rather than automatically declaring a speedup. Frame p95
describes frames, not app-launch latency.

API 35 x86_64 with software rendering on a shared GitHub runner is useful for
functional checks and exploratory A/B results. It cannot establish physical
device startup, smoothness or RAM improvements. Profiles may increase compiled
code/storage and mapped memory. Keep them only with a reproducible net benefit;
do not promise lower RAM. Verify the generated files, R8 mapping, startup layout
and APKs before a review PR; bring validated profiles back from the CI artifact.

All comparison builds pass the same `kittytuneVersionCode` Gradle property so
the existing time-based version code cannot change BuildConfig between APKs.
Ordinary release builds retain the original version-code calculation.

References: [profile generation](https://developer.android.com/topic/performance/baselineprofiles/create-baselineprofile),
[configuration](https://developer.android.com/topic/performance/baselineprofiles/configure-baselineprofiles),
[Baseline vs Startup](https://developer.android.com/topic/performance/baselineprofiles/difference-baseline-startup).
