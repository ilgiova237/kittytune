# Focused prepared-graphics reopening check

This experiment reuses the exact two R8 app APKs from successful run 47183530600
(commit d68eee81fb2b2df66d4faaefc920fc31ca8cb609). Their SHA256 values and package,
profileability and fixture DEX class are checked before installation. It compiles
only a standalone instrumentation-host APK with the same benchmark dependencies
and canonical journey source; its Gradle project has no application-project
dependency. A dry-run guard refuses tasks from any subproject.
It does not generate profiles or rebuild/retest Android/Wear.

Only WarmReopenBenchmark.preparedLibraryReopen runs. Every setup performs three
identical Library launches with the same clear-task lifecycle and a 1500 ms
settle after rendered Library content. It presses Home between them and before
the measured reopening. No force-stop or shader-cache reset takes place between
preparation and measurement. The measured process must match the prepared PID.
Preparation timings and PIDs are retained, including the WARM rule's initial
unmeasured rehearsal. Slow measured samples are never dropped or selectively
rewarmed. Both conditions receive the same setup, without extra ART compilation
warmup iterations, though normal JIT work during graphics preparation can occur.

Two rounds use A/B/C then C/B/A order: no-startup-none, no-startup-baseline,
startup-baseline. Each case measures five reopens: six tests, 30 measured launches.
This is a prepared-graphics scenario; it does not replace the ordinary warm-start
results or establish first-use costs. It measures TTID only. There is no new RAM
claim. Inspect all measured Perfetto traces for first-frame GL/context work and
the preparation logs before claiming the graphics state was comparable. Equal
setup actions alone do not guarantee equal graphics-cache state on the emulator.

The focused workflow uses its own branch and does not trigger app-profiles.yml.
Existing inputs are re-uploaded separately before the original artifact expires.
Raw results/traces/logs are retained for 14 days. The local ZIP remains available
as a fallback if GitHub's original artifact expires before download.

A green job means the test ran successfully, not that performance passed a gate.
Review per-round distributions and remaining shader/context activity. Do not
declare no regression from a pooled median or use five samples to estimate a
robust p95. Existing cold-start and memory uncertainties still apply. Open a
review PR only if the combined evidence supports the requested behavior and
performance condition; do not silently relaunch the full suite.
