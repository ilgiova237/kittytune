# Artist profile cache implementation plan

Goal: remove full-profile scans from artist lookup/search, bound retained profile data and keep disk work off the UI thread. Existing offline data, provider keys, visible content and profile refresh policy must remain available.

1. Extract the existing CachedArtistProfile model unchanged into an Android-free source file. Add a pure ArtistProfileStore with exact canonical-key access, buffered reads/writes and atomic file replacement. Retain the existing primary/name file formats and names.
2. Persist lightweight per-file user headers in a versioned index outside the .json profile namespace. Validate file mtime/length to invalidate metadata. A cold legacy scan parses equivalent non-list fields while streaming past safe-adapter track/playlist lists; warm scans reuse metadata. Read the full profile only for matching candidates. Keep literal names and duplicate-name/provider behavior, and test malformed files and index recovery.
3. Limit complete-profile cache entries to six with an 8 MiB serialized-weight budget (not a claim of an 8 MiB Android heap cap). Count aliases conservatively. Oversized profiles remain on disk and can still be loaded. Serialize disk updates; use request revisions so older queued writes cannot overwrite newer aliases.
4. Make wrapper reads/writes suspend on IO, including profile reads and offline search. Route profile loading through a cancellable/coalescing request owner; delegate between provider paths within the same structured job. Propagate cancellation and prevent cancelled finally blocks from publishing/cache-saving stale state.
5. Regression tests: content parity, canonical aliases, legacy fallback, malformed index/profile recovery, live edits/delete, bounded retention/oversize reload, write ordering, concurrent callers, immutable typed cache hits, request dedup/cancellation/retry. Benchmark the actual new store against the frozen old scan on synthetic data, reporting component allocation/time only.
6. Independent review, focused local verification, Android/Wear build and emulator regressions on official GitHub. No merge/release. Stop once checks are launched.

## Review/verification checkpoint

Fourteen local JVM tests pass against the production store/model/request owner. Full-name lookup loads one requested profile; warm artist enumeration reads no full profiles or headers. Legacy files, malformed metadata/index, total retention budget, oversized disk reload, serialization failure, revision ordering and concurrent use are covered.

The independent reviewer found no unresolved Critical/Important issue. A profile-completion flag protects early-return shortcuts after interrupted loads. Provider delegation retains completion state until actual profile mutation begins. Cancellation is propagated through catch handlers; cancelled finalizers do not publish/save a stale page.

The emulator regression exercises the real ProfileViewModel offline, restores complete cached content from a partial user header, switches rapidly between profiles, and monitors cache IO on Main with StrictMode.

Limits: cached hits retain the old external-file mutation semantics until invalidation/eviction; per-file atomic writes do not form a cross-file transaction under process death. Cold metadata rebuild still parses nested SpotifyArtist fields to preserve malformed-data validation, then discards them. Android/device whole-app memory/latency gains remain unmeasured.

Latest synthetic JVM medians: old full scan 94–112 ms; cold index rebuild 36–41 ms; warm index approximately 1.8–1.9 ms per scan. Allocated bytes approximately 88.1 MB old, 454 KB cold, 11.4 KB warm. These are allocation/workload measurements, not retained Android RAM.
