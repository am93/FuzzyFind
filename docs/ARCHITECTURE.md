# FuzzyFind architecture

FuzzyFind provides fast fuzzy search over the packages and artifacts (services, document types, schemas, adapter
connections, triggers, ...) of webMethods Integration Server (IS) instances, inside Eclipse. It is **read-only** towards
the server and builds on **JDK 17 at most** (class files major <= 61).

## Modules

- `FuzzyFindTarget`: target platform (Eclipse 2022-09 + Orbit JUnit 5).
- `FuzzyFind` (`org.brlog.fuzzyfind`): the single runtime bundle. Packages below.
- `FuzzyFind.tests`: fragment with 163 JUnit 5 tests (mock IS with ASSUMED fixtures; no UI harness).
- `FuzzyFindFeature`, `FuzzyFindRepository`: feature and p2 repository (category "FuzzyFind").

## Packages and the interface contract

All packages except `ui` are SWT-free and exported. The types listed here are the **contract**: implementations are written
against them and they change only by agreement with the lead.

| Package | Types | Role |
|---|---|---|
| `model` | `ArtifactType`, `ServerProfile`, `PackageInfo`, `ArtifactId`, `ArtifactRecord`, `ScanStatus`, `PackageScanResult`, `ScanReport`, `ProfileRepository` | Immutable data classes (defensive copies) plus the profile persistence interface |
| `connector` | `IsConnector`, `IsConnectorFactory`, `CredentialsProvider`, `ReadOnlyServiceAllowlist`, `ConnectorException`(+`ErrorKind`), `ConnectionStatus`, `CancellationToken`, `CredentialScrubber` | Read-only access to an IS |
| `index` | `IndexStore`, `IndexGeneration`, `IndexSnapshot`, `ArtifactIndex`, `IndexMigrator`, `CacheLocator` | Per-profile, generation based persistent cache |
| `search` | `SearchEngine`, `SearchQuery`, `SearchFilter`, `SearchFilters`, `SearchResult`, `ScoredArtifact`, `MatchRange`, `MatchField` | Fuzzy matching over `ArtifactIndex` views |
| `scan` | `ScanService`, `ScanHandle`, `ScanListener`, `ScanProgress`, `ScanAlreadyRunningException` | Orchestrates discovery into index generations |
| `discovery` | `ArtifactDiscoverer`, `PackageScanner`, `DiscoveryOptions`, `DiscoveryResult`, `Enrichment` | Package/folder walk, failure policy, trigger/schedule/connection enrichment (no index access) |
| `prefs`, `security` | `ProfilesStore`, `ProfileCodec`, `ProfileValidator`, `GeneralSettings`, `SecureStoreCredentialsProvider` | Profile and settings storage, Secure Storage credentials (SWT-free) |
| `ui`, `ui.model`, `ui.open` | `FuzzyFindView`, preference pages, `ProfileDialog`; SWT-free view logic (`ui.model`, `ui.open`); `ArtifactOpener` | The only SWT/JFace code is in `ui`; compiled and reviewed but never run in a live workbench |
| root | `Activator`, `FuzzyFindServices` | Lifecycle, credential-scrubbed logging, `cacheLocator()`; `FuzzyFindServices` is the only place that constructs implementations |

## Data flow

    IS server --(HTTP/HTTPS, allowlisted read-only services)--> IsConnector
       -> ScanService -> ScanRunner -> ArtifactDiscoverer: listPackages, drop excluded (no request, artifacts dropped) / disabled (artifacts kept),
          listChildren per folder (folders -> leaves), optional trigger/schedule/connection enrichment
       -> IndexStore.beginGeneration(): addPackage / addArtifacts (new generation, invisible to readers)
       -> commit(ScanReport) only if status is SUCCESS or PARTIAL; atomic swap of CURRENT
       -> IndexStore.openCurrent() -> IndexSnapshot -> ArtifactIndex (read view)
       -> SearchEngine.search(SearchQuery, indexes, CancellationToken) -> SearchResult (ScoredArtifact + MatchRange)
       -> UI (debounce, cancel superseded searches, highlight ranges)

## Security and safety rules

- Read-only: every request passes `ReadOnlyServiceAllowlist.requireAllowed(...)`. The list holds exactly seven read-only
  services (see IS-API.md), is a compile-time constant, and has no runtime or preference extension.
- Passwords never live in `ServerProfile`, index, preferences or logs. `CredentialsProvider` supplies a `char[]` per request
  (caller zeroes it); storage is Eclipse secure storage (`org.eclipse.equinox.security`).
- `ConnectorException` messages, `ConnectionStatus` and `Activator.log*` pass through `CredentialScrubber`; exception
  causes are not attached to log entries.
- TLS errors are reported as `ErrorKind.TLS`; no trust-all, no silent downgrade to HTTP.
- A failed or cancelled scan never replaces the current index (`ScanStatus.isCommittable()`).
- The index is a rebuildable cache; unknown schema versions without migrator chain are treated as absent.
- `CacheLocator` rejects profile ids that could escape the cache root.

## Concurrency

One scan per profile (`ScanAlreadyRunningException`); one open `IndexGeneration` writer per store; any number of
`IndexSnapshot` readers, each seeing a consistent generation. `ScanListener` callbacks run on the scan thread. Search and
scan take a `CancellationToken` and return partial/flagged results instead of throwing.

## Extension points

- New artifact kinds: `ArtifactType.register(id, name, iconKey)`; unknown persisted ids round-trip via `ArtifactType.of`.
- New search filters: implement `SearchFilter` and add via `SearchQuery.Builder.filter(...)`.
- Index format changes: bump `IndexStore.CURRENT_VERSION` and provide an `IndexMigrator`.
