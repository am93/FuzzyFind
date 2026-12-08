# Index format and persistence

The index is a rebuildable cache of server metadata. It never contains credentials (`ServerProfile` has no password;
the writer only serialises `ArtifactRecord`, `PackageInfo` and `ScanReport`).

## Layout

    <cache root>/<profileId>/CURRENT          pointer: ASCII generation number + LF
    <cache root>/<profileId>/gen-N/index.dat  one committed generation (single file)
    <cache root>/<profileId>/tmp-N/           generation under construction (never read)

`profileId` must match `CacheLocator`'s safe-id rule, otherwise the store constructor throws.

## Commit protocol (`FileIndexStore`)

1. `beginGeneration()` removes stale `tmp-*`/`mig-*`, picks N = highest known generation + 1, opens `tmp-N/index.dat`.
2. `addPackage` / `addArtifacts` stream records to the file (packages are kept in memory and written at commit).
3. `commit(report)`: refuses non-committable reports (aborts instead), copies carry-over records, writes packages,
   footer and CRC trailer, fsyncs, then re-reads and verifies the whole file.
4. Rename `tmp-N` to `gen-N` (atomic, retried a few times with short backoff on `IOException`, e.g. Windows
   `AccessDenied` while a virus scanner holds the file), write `CURRENT.tmp`, fsync, atomic rename onto `CURRENT`,
   best-effort fsync of the directory (not possible on every platform).
5. The commit is complete once `CURRENT` is replaced; the writer is marked finished. Then generations older than N-1
   are deleted BEST EFFORT: a failure (open handle, permissions) is ignored and retried by the next commit; it never
   turns a committed scan into a failure. The newest and one predecessor are kept, so a bit-rotted newest file still
   falls back to a valid one.

`openCurrent()` tries the generation named by `CURRENT`, then all other `gen-*` newest first; the first that passes
magic, version, structure and checksum wins. If none does the index is absent (rescan). A crash at any point leaves
either the old state or the new one; a half-written `tmp-N` is ignored and deleted later. This crash-safety claim was
verified (by reasoning and the tests) only on macOS/APFS with a POSIX rename; on Windows (rename of a directory is
atomic only when the target does not exist, and fsync of directories is unsupported) and on network file systems it is
NOT verified and should be treated as best effort. The cache is rebuildable, so the worst case is a rescan.
Readers get immutable in-memory snapshots, so commits never affect them. One writer per store
(`IllegalStateException` otherwise). Not safe against two Eclipse processes writing the same profile.

## File format, schema version 1 (big endian, varint = LEB128 unsigned, zigzag for signed)

    magic     8 bytes  46 46 49 44 58 0D 0A 1A  ("FFIDX\r\n\x1a")
    version   int32    schema version (IndexStore.CURRENT_VERSION)
    generation int64 ; createdAt int64 (epoch millis) ; profileId string
    entries   tag byte: 1 package | 2 record | 3 end
      package: string name, string description, u8 enabled, u8 hasVersion [string], u8 hasModified [zigzag]
      record : dict package, string qualifiedName, u8 nameFlag [string name if 1; else part after last ':'],
               dict namespace, dict typeId, string description, u8 dispFlag [string displayName if 1; else name],
               dict parentFolder, u8 hasModified [zigzag], varint extraCount, {dict key, string value}*
      end    : varint recordCount, varint packageCount, u8 hasReport [report]
      report : string profileId, string status, instant started, instant ended, varint n {string package,
               string status, varint count, varint durationMillis, string message}*, strings skipped, strings errors,
               [string serverFingerprint]   (optional trailing field, lowercase `scheme://host:port`; absent in reports
               written before it existed, read as "unknown")
    trailer   8 bytes  CRC-32 of every byte before it (zero extended to 64 bit)

string = varint UTF-8 byte length + bytes. dict = varint 0 followed by a new string (defined on first use, gets the
next id) or varint id+1 for a previous one; this interns package names, namespaces, type ids and extra keys, both on
disk and in memory after load (the same `String` instance is shared). Duplicate ids: the FIRST written wins (the scanner
writes fresh records before carried-over ones, so fresh data can never be shadowed by old data). Records are
sorted in natural `ArtifactRecord` order on load (cheap, input is mostly sorted runs).

Unknown artifact type ids round-trip through `ArtifactType.of`.

Records are ITEMS only: scans no longer write `folder` records (folders are traversal-only). Each record carries package,
type, name, qualified name, namespace (dotted folder path relative to the package root) and the description when the
server provided one. The format itself is unchanged (version 1); `folder` records of indexes written by older builds still
load, are never carried over into a new generation and disappear with the next scan.

## Migration

`IndexMigrator`s are passed to the three-argument constructor. A generation with an older version and a complete
chain `from -> ... -> CURRENT_VERSION` is copied to `mig-*`, migrated there (each step must yield the next version),
verified, and its `index.dat` atomically moved back. Missing chain, failing migrator, or a version newer than this
build means the generation is skipped. `IndexSnapshot.schemaVersion()` reports the version the file had before migration.

## Carry-over of previously indexed packages

Two layers cooperate; the scanner (`ScanRunner`) is the authority for PARTIAL packages, the store only handles the
coarse cases. At `commit(report)` the previous current generation is consulted per package:

| Report says | Result |
|---|---|
| package `SUCCESS` | previous artifacts dropped; only newly added ones remain (stale, removed or renamed artifacts vanish) |
| package `FAILED` | previous artifacts kept unless the new generation re-added the same id (new wins) |
| package `PARTIAL` | NOT carried by the store: the scanner has already written fresh records plus exactly the previous records below the folders it could not read (skipping every id it read fresh) |
| listed in `skippedPackages` (packages disabled on the server) and no package result | previous artifacts kept |
| listed in `excludedPackages` (profile list or global regex) or not mentioned at all | dropped, and the package is not written to the new generation; the scanner makes no request for it |
| not mentioned anywhere | dropped (package no longer exists) |
| any package, but the previous generation's report has a different `serverFingerprint` than the new report | NOTHING carried over (the profile now points to another server); a missing fingerprint on either side counts as "same" |

Report format: `ScanReport.excludedPackages()` is stored as an OPTIONAL trailing field of the report (after the server
fingerprint, which is then written even when empty) and only when the list is non-empty. Indexes of scans without
exclusions are therefore byte-identical to those of earlier builds, and a new build reads old indexes unchanged (empty
list). An OLD build opening a generation that contains the field treats it as unreadable ("trailing bytes") and falls back
to the previous generation or asks for a rescan; the cache is rebuildable, so the format version is not bumped. A cache
purge (`ExclusionPurger`) is a normal `beginGeneration`/`commit` whose report is the previous one minus the purged packages
(their results and skipped entries removed, names added to `excludedPackages`), so readers switch atomically and a
concurrent scan or second writer makes one of them fail cleanly ("busy").

Scanner guards compute the previous total on the non-excluded packages only (see below). Items resolved with `getNode`
carry `typeSource=getNode` in `extra` next to the usual raw type values.

`PackageInfo` of kept packages is carried over unless the scanner supplied a fresh one. Scanner-side guards (see
`ScanRunner`): a package that returns zero artifacts although the previous index had some is treated as PARTIAL and
keeps its previous artifacts; a scan that reads no artifacts at all, or whose artifact count is below 50% of a previous
index of more than 100 artifacts, is committed as PARTIAL with an explanatory error (for the drop, the previous
artifacts of the scanned packages are merged in; first-written-wins keeps fresh data). A scan reads at most
`DiscoveryOptions.maxTotalArtifacts()` (default 1,000,000) artifacts; beyond that the remaining packages are not
scanned (reported FAILED per package so their previous artifacts are kept) and the scan is PARTIAL.

## Measured (this machine only, Apple laptop, JDK 17)

200,000 synthetic records: write + verify about 0.2 s, cold load about 0.1 s, file about 8.5 MB. See
`FileIndexStoreTest.largeIndexLoadsQuickly`.

## Decision record: no Lucene, no SQLite

- Java 17 maximum and OSGi/Tycho packaging: Lucene 9+ needs Java 11+ but pulls module/MethodHandle tricks and 3-5 MB of
  bundles that must be available as p2 dependencies; SQLite needs per-platform native JDBC libraries (or a pure-Java
  port with licensing and size costs). Both enlarge the target platform and the supply-chain surface of a
  security-sensitive tool.
- The data set is small (up to roughly 500k short records) and always fully scanned per keystroke in memory; an
  inverted index or SQL engine would not beat a prefiltered linear scan (see `SEARCH.md`: well below 100 ms warm for
  500k records) and fuzzy/camel-case ranking is custom anyway.
- The store only needs atomic whole-generation replacement, which a single checksummed file plus rename provides with
  about 600 lines of pure JDK code and no native components.
