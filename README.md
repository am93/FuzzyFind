# FuzzyFind

FuzzyFind is an Eclipse plug-in that adds fast fuzzy search over the packages and artifacts of one or more webMethods
Integration Server (IS) instances. It reads the namespace of a server once (a "scan"), keeps a local index on disk and
then answers every keystroke from that local index, so searching works instantly and also when the server is offline.

It is **strictly read-only** towards the server: it only sends HTTP GET requests to a fixed allowlist of seven list/get
services and never creates, changes, deletes, locks or runs anything.

> **Status: early version (0.5.1-SNAPSHOT), not verified against a real Integration Server or a running Designer.**
> See [Verification status](#verification-status) before relying on any statement below.

## Contents

- [Verification status](#verification-status)
- [Main functionality](#main-functionality)
- [Supported Designer and Java versions](#supported-designer-and-java-versions)
- [Architecture overview](#architecture-overview)
- [Build](#build)
- [Installation and uninstallation](#installation-and-uninstallation)
- [Integration Server connection](#integration-server-connection)
- [Indexing and rescanning](#indexing-and-rescanning)
- [Searching](#searching)
- [Supported artifact types](#supported-artifact-types)
- [Known limitations](#known-limitations)
- [Testing](#testing)
- [Capturing real fixtures and reporting back](#capturing-real-fixtures-and-reporting-back)
- [Further documentation](#further-documentation)
- [License](#license)

## Verification status

This section is the honest summary. Everything not listed under "Verified" must be treated as unverified.

**Verified (by the build and the automated tests, on a development machine, JDK 17 + Maven 3.9.11 + Tycho 4.0.13):**

- The project builds with `mvn -B clean verify` and produces a p2 repository; the 187 JUnit 5 tests pass (see
  [Testing](#testing)). All class files are Java 17 (major version 61) or older.
- Connector behaviour against an **in-process mock IS** that returns **invented ("ASSUMED") responses**: HTTP Basic
  header, GET only, allowlist enforcement, no redirect following, status code mapping (401/403/404/timeouts), response
  size cap (8 MiB), a rejected self-signed certificate (TLS validation is not weakened).
- Discovery, scan, partial/failed/cancelled semantics, carry-over of old data, index persistence (atomic generations,
  checksum, crash fallback), fuzzy search ranking and its performance on 500,000 synthetic records, profile storage,
  validation, and the SWT-free view-model logic.

**NOT verified:**

- **No real Integration Server was available.** The service names, URL form, JSON response shapes, node type strings and
  required permissions come from a web research pass (forum threads and one open-source client) and are documented in
  [docs/IS-API.md](docs/IS-API.md) as CONFIRMED / PARTIAL / UNVERIFIED. All fixtures in the tests are invented
  (`ASSUMED_*.json`). Against a real server the mapping may need adjustments, and artifact types may be reported as
  "Unknown" or be missing.
- **No live Eclipse workbench was available.** The UI (view, preference pages, dialogs) is compiled and was code
  reviewed, but it has **never been run**. Widgets are not unit tested. Installation into Designer, the view layout,
  secure storage prompts and the preference pages are untested.
- **Designer compatibility is unverified.** The target is webMethods Designer 11.1, but whether this plug-in installs
  and runs in it was not tested (see next section).
- **Opening an artifact in Designer is unverified.** No public API for it was found. Built-in best-effort openers exist
  (a workspace-resource guess and a user-configured command) plus the view menu action "Copy Designer integration
  report" to collect the facts needed; without a match "Open in Designer" is disabled and Enter copies the name to the
  clipboard. Paste the report back to make this real. See
  [docs/DESIGNER-INTEGRATION.md](docs/DESIGNER-INTEGRATION.md).
- Which Integration Server account and permissions are sufficient is unverified.
- Whether the seven allowlisted services are free of side effects is unverified (they are read-style by name and by the
  evidence in the research, but the vendor does not document them as such; `wm.server.*` and `wm.art.*` are internal,
  undocumented services that may change between versions).
- TLS against a real server with a private CA, proxies, clustered IS, very large installations, and the
  `FuzzyFindRepository` p2 repository installed into a real Eclipse or Designer.

## Main functionality

- Fuzzy, typo tolerant search over artifact names, qualified names, packages, namespaces and descriptions, with camel
  case / separator awareness, ranking by relevance, bold match highlighting, and filters for type, package and
  namespace prefix.
- One or more server profiles; each has its own local index. The view searches the profile selected in the view.
- Manual scans ("Rescan") that walk every package folder by folder down to the leaves and index the items found there
  (services, document types, specifications, schemas, triggers, connections, ...; folders are only walked, not indexed) into a new index generation; the previous index stays
  in use until the new one is complete, and a failed or cancelled scan never replaces it.
- Search works on the local index, also when the server is unreachable.
- Result actions: copy the qualified name, copy the path (`relative/path/name`), copy the last scan report, show all indexed metadata. The result table shows
  Package, Type, Name and Path (the item's folder path relative to its package); folders are not listed as items.
- Credentials are kept in Eclipse Secure Storage; the index, preferences and logs contain no passwords.

## Supported Designer and Java versions

| Item | Value | Confidence |
|---|---|---|
| Target product | webMethods Designer 11.1 | **Compatibility UNVERIFIED** |
| Build base (target platform) | Eclipse 2022-09 (4.25), the first Eclipse release that requires Java 17 | Verified (it builds) |
| Designer's real Eclipse base | **Unconfirmed.** Designer 11.1 is probably built on Eclipse 4.25 / Java 17, but only partial evidence exists | Unconfirmed |
| Bundle execution environment | `JavaSE-17` | Verified |
| Bundle dependencies | `Require-Bundle`: `org.eclipse.ui`, `org.eclipse.core.runtime`, `org.eclipse.equinox.security`; `Import-Package`: `javax.net.ssl` only (no `java.net.http`, no direct `org.eclipse.jface`); no minimum versions | Verified (manifest) |

If Designer is built on an older Eclipse or an older JRE (for example Java 11 or 8), the plug-in will not resolve
because it requires `JavaSE-17`. Check Designer's own Java version (Help > About > Installation Details > Configuration)
before installing. Please report the outcome (see [Capturing real fixtures and reporting back](#capturing-real-fixtures-and-reporting-back)).

### Java requirements for building (17 is the maximum)

- **JDK 17.0.x** (the build and the shipped class files must not need anything newer; class file major version <= 61).
- **Apache Maven 3.9.x** (3.9.11 was used).
- **Tycho 4.0.13**, pinned in the root `pom.xml` (`tycho.version`).
- **Maven 3.10+ is not supported:** it uses maven-resolver 2.x, which Tycho 4.x does not work with.
- **Tycho 5 is not supported:** Tycho 5.x requires JDK 21, which would break the Java 17 maximum.
- No dependency or build plugin may require Java 18 or newer. `JavaCompatibilityTest` and `tools/check-bytecode.sh`
  enforce the class file level.

## Architecture overview

Single runtime bundle `org.brlog.fuzzyfind`, plus a test fragment, a feature and a p2 repository. Only the `ui` packages
use SWT/JFace; everything else is plain Java and unit testable.

Data flow:

    Integration Server
       |  HTTP(S) GET /invoke/<folder>/<service>, Basic auth, Accept: application/json
       v
    connector   HttpInvokeConnector + ReadOnlyServiceAllowlist + ResponseMapper (JSON -> model)
       v
    discovery   ArtifactDiscoverer / PackageScanner: list packages, drop excluded and disabled ones,
                walk folders one listing call at a time, add trigger / connection / schedule details
       v
    index gen.  ScanRunner writes a NEW generation through IndexStore (invisible to readers);
                commit only for SUCCESS or PARTIAL, then atomic swap of the CURRENT pointer
       v
    search      FuzzySearchEngine over an immutable in-memory snapshot of the current index
       v
    UI          FuzzyFindView: debounce, cancel superseded queries, highlight, filters, status line

| Package | Role |
|---|---|
| `model` | Immutable data classes: `ServerProfile`, `ArtifactRecord`, `ArtifactType`, `PackageInfo`, `ScanReport`, ... |
| `connector` | Read-only access to IS: `HttpInvokeConnector`, `ReadOnlyServiceAllowlist`, `ResponseMapper`, `CredentialScrubber` |
| `discovery` | Turns connector calls into artifact records, with failure policy and guards |
| `scan` | `ScanService` / `ScanRunner`: background job, one scan per profile, commit or abort |
| `index` | `FileIndexStore`: per-profile, generation based, checksummed single-file cache |
| `search` | `FuzzySearchEngine`, scoring tiers, filters, highlight ranges |
| `prefs`, `security` | Profile storage and validation, general settings, Secure Storage backed credentials |
| `ui`, `ui.model`, `ui.open` | View, preference pages, dialogs; SWT-free view logic; extension point for openers |

Exported packages (see `META-INF/MANIFEST.MF`): `connector`, `discovery`, `prefs` and `security` are exported `x-internal` (not API); the contract packages `model`, `index`, `scan`, `search` and `ui.open` (plus the root, `ui` and `ui.model` packages) are exported without the flag.

Details: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/IS-API.md](docs/IS-API.md),
[docs/INDEX-FORMAT.md](docs/INDEX-FORMAT.md), [docs/SEARCH.md](docs/SEARCH.md), [docs/UI.md](docs/UI.md).

## Build

Requirements: JDK 17.0.x, Maven 3.9.x, network access to `download.eclipse.org` (Eclipse 2022-09 release repository and
Orbit 2022-09) for the target platform. Make sure `java -version` and `mvn -version` report JDK 17 and Maven 3.9.x.

    cd FuzzyFind                      # the repository root (contains pom.xml)
    mvn -B clean verify               # compile, run all tests, build the feature and the p2 repository
    tools/check-bytecode.sh           # every class file and jar under target/ must be major version <= 61

If your default JDK is not 17, point `JAVA_HOME` at a JDK 17 for the command, for example on macOS with Homebrew:

    JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home mvn -B clean verify

Results:

- p2 repository: `FuzzyFindRepository/target/repository`
- zipped repository: `FuzzyFindRepository/target/org.brlog.fuzzyfind.repository-0.5.1-SNAPSHOT.zip`

More build details: [BUILD.md](BUILD.md).

## Installation and uninstallation

Install as a local p2 repository (this is how a build is tested; no update site is published):

1. Build (above). If the repository lives on another machine, unzip
   `org.brlog.fuzzyfind.repository-0.5.1-SNAPSHOT.zip` there.
2. In Designer: **Help > Install New Software...**
3. Click **Add...**, then **Local...**, choose the directory `FuzzyFindRepository/target/repository`, give it a name
   (for example "FuzzyFind local") and confirm.
4. **Untick "Group items by category"** (otherwise the list may appear empty), tick **FuzzyFind**, and continue through
   the wizard. Accept the license (MIT). There are no third-party runtime dependencies. The plug-in is not signed, so
   Eclipse shows an "unsigned content" warning; this is expected.
5. Restart when asked.
6. **Window > Show View > Other... > FuzzyFind > FuzzyFind**.
7. Open **Window > Preferences > FuzzyFind > Servers** (or the view's "Manage profiles..." button) and add a server.

If the install fails with a missing requirement such as `JavaSE 17`, Designer's runtime is older than the build
assumes; the plug-in cannot be installed there (see the Java section above).

**Uninstall:** Help > About (or Eclipse > About) > Installation Details > Installed Software, select FuzzyFind,
**Uninstall...**, restart. This does not delete your data. To remove it as well, first use Preferences > FuzzyFind >
Servers > Remove for each server (this deletes the stored password and the cached index) or Preferences > FuzzyFind >
Cache > Clear cache. Server profile settings remain in the workspace preferences of the Designer workspace, and secure
storage entries under the node `/org.brlog.fuzzyfind/<profileId>` are removed only by the Remove action.

## Integration Server connection

### Profiles

Add profiles under **Window > Preferences > FuzzyFind > Servers**:

| Field | Meaning |
|---|---|
| Name | Display name; must not be empty |
| Protocol | `http` (default port 5555) or `https` (default port 5543, UNVERIFIED default) |
| Host | Bare host name or address; no scheme, path or credentials (validated) |
| Port | 1 to 65535 |
| User | IS user name |
| Password | Stored in Eclipse Secure Storage, never in the profile; leave empty on edit to keep the stored one; a "Remove the stored password" option exists |
| Excluded packages | Exact package names that are never scanned and not kept in the cache (see also the regular expression exclusions below) |
| Connect / read timeout | 1 to 3600 seconds (defaults 10 and 60) |

**Test connection** (profile dialog and the view; not the Servers preference page) sends one read-only request, `packageList`, and shows
the result without credentials: the number of visible packages, or the error kind (authentication, forbidden, TLS,
network, timeout, protocol, unsupported). Using `http` together with a user or password shows a warning, because the
password then travels unencrypted; saving is not blocked. Prefer `https`.

### Account and permissions

Use a **dedicated, non-production-first, read-only account**. Whether a certain ACL group is enough is **UNVERIFIED**:
FuzzyFind needs the account to be allowed to invoke `wm.server.packages:packageList`, `wm.server.ns:getNodeList` (and
`getNode`), and optionally `wm.server.triggers:getTriggerReport`, `pub.scheduler:getUserTaskList` and
`wm.art.admin.connection:listAllResources`. Those are administrative services, so a plain developer or default account
may be refused (HTTP 403). The minimum group and the behaviour for packages the account cannot read are unknown; the
enrichment services (triggers, schedules, connections) are optional and their failure only adds a note to the scan
report. Please report what your IS needed.

### TLS

HTTPS uses the JVM's normal certificate validation and host name verification, unchanged. There is no "trust all"
switch, no custom trust manager and no silent fallback from https to http; redirects are never followed. A rejected
certificate shows as a TLS error and the scan fails without touching the existing index. This is tested against a
self-signed certificate.

If your IS uses a certificate from a **private CA** (or a self-signed one), do not try to switch checks off. Make the
JVM that runs Designer trust that CA instead:

1. Find the Java runtime Designer uses (Help > About > Installation Details > Configuration, property
   `java.home`, or the `-vm` entry in `Designer.ini`).
2. Import the CA certificate (PEM or DER) into that runtime's trust store, for example:

        keytool -importcert -alias my-company-root-ca -file my-root-ca.pem \
                -keystore "<java.home>/lib/security/cacerts" -storepass changeit

   This needs write permission to that directory and is overwritten when the bundled JRE is replaced.
3. Alternatively keep a separate trust store and point the JVM at it in `Designer.ini`, below `-vmargs`, one option per
   line:

        -Djavax.net.ssl.trustStore=/path/to/company-truststore.jks
        -Djavax.net.ssl.trustStorePassword=changeit

   Note that this replaces the default trust store for all of Designer's TLS connections, so include the public CAs
   you still need.
4. Restart Designer. The host name in the profile must match the certificate (subject alternative name).

These are standard JVM mechanisms; they were not exercised against Designer.

### Credential security

- Passwords are stored with Eclipse Secure Storage (`org.eclipse.equinox.security`), node `/org.brlog.fuzzyfind/<profileId>`,
  key `password`, encrypted. If secure storage is locked or its master password prompt is cancelled you get a message;
  there is **no plaintext fallback**: the profile is saved but the password is not.
- A password is never part of `ServerProfile`, the index, the preferences or log entries. Messages and log entries pass
  through a scrubber that masks URL user info, `Authorization` headers and `password=`-style values; exception causes
  are not attached to log entries.
- The connector reads the password per request as a `char[]` and zeroes that array after use. The derived Basic-auth
  header `String` (which contains the encoded password) cannot be zeroed and lives until garbage collection.
- Honest caveats: the Equinox secure storage API takes a `String`, so the password exists as a String inside
  the backend (secure storage) and in the SWT `Text` widget copies (profile dialog); these are not zeroed. Basic auth over plain `http` is not encrypted. The scrubber is best
  effort defense in depth.
- The index cache holds server metadata only (names, descriptions, package names, dates). Treat it as confidential
  corporate data anyway.

## Indexing and rescanning

**Initial indexing.** Nothing is scanned automatically. After adding a server, select it in the view and click
**Rescan** (toolbar, or "Rescan this server" in the context menu). Until then the view says "No index yet. Choose a
server and click Rescan." The scan runs as a background job (not blocking the UI) with a progress bar and the current
package; the button turns into **Cancel Scan**. Only one scan per profile runs at a time.

**Rescanning is manual only.** There is no automatic or scheduled refresh, and the index does not notice changes made on
the server. Rescan after packages or services were added, renamed or deleted.

**What a scan does.** It lists the packages (excluded and disabled packages are skipped; no request at all is made for
an excluded package), then lists every package folder by folder down to the leaves, one request per folder, and optionally
fetches trigger, scheduler and adapter connection details once per scan. Items for which the listing reports no type at
all ("Unclassified") are then looked up one by one with the read-only `wm.server.ns:getNode` (see "Resolving types").

**Resolving types.** If `getNodeList` leaves an item without any type value, the scan asks `getNode?name=<qualified name>`
for it and maps the answer (the `node.ndf` spelling: `node_type=record` for document types, `schema`, `svc_type` for
services, ...) with the usual type table; the node may be nested under `node` or sit at the top level. Nothing is ever
guessed from names: an item whose lookup fails or carries no type stays Unclassified and the report says "N items could not
be classified". The lookups are sequential and cancellable; the status line shows "Resolving types (n/N)". Results of the
previous index are reused (a rescan does not repeat the requests for items already resolved). Preferences > FuzzyFind:
"Resolve unclassified types with extra requests" (default on) and "Max extra type requests per scan" (default 20,000;
beyond it items stay Unclassified and the report says so). After 10 failed lookups in a row the scan stops asking. The scan
trace lists the `getNode` request shape, a sample of the first answer and a survey of the types it produced.

### Excluding packages by regular expression

Preferences > FuzzyFind > **Exclusions** holds a list of regular expressions (Add / Edit / Remove / Up / Down, a check box
per entry). A package whose **whole name** matches any enabled entry (`Matcher.matches()`) is excluded: it is not scanned
(no request is made for it) and it is not saved in the cache; artifacts of such packages already in the cache are removed
by the next scan or at once by **Purge excluded packages from cache now**. Matching is case-sensitive (IS package names
are); put `(?i)` in front for a case-insensitive entry. Examples: `Wm.*` (every package starting with Wm), `.*Test`
(ending in Test), `(?i)^zz.*` (starting with zz in any case), `(Default|WmRoot)`. Entries are validated when typed (blank,
control characters and invalid syntax are refused with the message shown inline). The page has a **Test** area: type a
package name to see which entries match it, and pick a server to see "Would exclude N of M packages" from its local index
(no server calls). The server profile's own list of exact excluded names is combined with the regexes (either excludes).
The search view hides artifacts of excluded packages immediately (results, Package filter and the `Indexed: N items`
count) and refreshes when the list or a profile's exclusions change; no rescan is needed for that. The purge button saves
the list and writes a new cache generation without the excluded packages, in a background job; it skips (and reports) a
server whose scan is running. Safety: matching reads the package name through a guard that aborts after about 1,000,000
character reads or 50 ms; a pattern that trips it is treated as "no match", is switched off for that scan and shown as a
warning in the Exclusions page and in the scan report (and an invalid stored entry is skipped with a warning, never an
exception). Note that JDK 17 happens to evaluate the classic `(a+)+$` quickly; `((a+)+)+$` or `(.*a){20}` still trip the guard.

**Excluded versus disabled.** An *excluded* package (profile list or regex) is dropped: its previous artifacts are NOT
carried over and it is not in the new index; the scan report lists it under "Packages excluded". A package that is merely
*disabled* on the server, or that FAILED in this scan, keeps its previous artifacts (reported under "Packages skipped").
The "dropped below 50%" and "read nothing" guards are computed against the previous artifacts of the non-excluded packages
only, so excluding packages never trips them.

| Result | Meaning | Index |
|---|---|---|
| Success | Everything requested was read | Replaced by the new generation |
| Partial | Some folders or packages could not be read (permission denied, timeout, unexpected response, depth or size limit), or the scan read nothing / dropped sharply (see below); the data read is usable. Shown as "Partial (N packages failed)", tooltip lists the problems | Replaced; PARTIAL packages are reconciled by the scanner (old records are kept only below unreadable folders); FAILED packages keep their previous artifacts whole |
| Failed | Nothing usable: authentication error, TLS error, no packages returned, every package failed, three packages in a row unreachable, or the index could not be written | **Old index is kept untouched** |
| Cancelled | Cancelled by the user | **Old index is kept untouched** |

Further rules:

- A folder that cannot be read is skipped and the package becomes Partial. A package whose root cannot be read, or that
  has 25 or more unreadable folders, is Failed. Authentication or TLS errors abort the whole scan.
- Limits per package: folder depth 64, 500,000 artifacts; hitting a limit makes the package Partial. A scan reads at
  most 1,000,000 artifacts in total; the remaining packages are then not scanned (reported failed, previous artifacts
  kept) and the scan is Partial. A response larger than 8 MiB is rejected.
- Guards against silent data loss: a scan that reads no artifacts at all, or whose count drops below 50% of a previous
  index of more than 100 artifacts, is committed as Partial with the previous artifacts merged back in. A package that
  returns zero artifacts although the previous index had some is Partial and keeps its previous artifacts.
- An unrecognised but non-empty JSON shape (for example a proxy or login page answering in JSON) is a PROTOCOL error
  (assumption A12), not "empty". Servers that ignore the `folder` parameter (they would return the same listing for
  every folder) are detected conservatively (identical answer to an ancestor's, retried once with the short folder name).
  When a package's walk finds no items, or is suspect, the flat service list of `wm.server.packages:packageInfo` is used as a
  fallback and the package is Partial ("document types and other non-service items may be missing"). **Copy scan trace**
  (View menu or result context menu) copies the request trace of the last scan; send it when a scan returns less than
  expected. Still unverified against a real 11.1 server (see docs/IS-API.md A13-A17).
- Changing the profile's server address (the `scheme://host:port` fingerprint) starts a fresh index: nothing is carried
  over from the index of the previous address.
- Enrichment listings that fail are reported as "Unavailable (not indexed): ..." and never fail a package. Scheduled
  tasks whose service is outside the scanned packages are not indexed.
- Old cache: a new generation is written to a temporary directory, verified (checksum), and swapped in atomically. The
  newest generation and one predecessor are kept. A crash or kill leaves either the old or the new index (verified on macOS only; best effort on Windows and
  network file systems; the rename is retried a few times). If the cache
  is damaged, FuzzyFind falls back to the older generation or treats the index as absent (rescan).
- Artifacts of packages that are merely disabled on the server are **not removed** from an existing index by a rescan
  (their previous artifacts are kept whole); packages excluded by the profile list or a regex ARE dropped at the next scan
  (or by the purge button). A package that really becomes empty on the server stays Partial (its old artifacts are kept)
  until the cache is cleared or the package is excluded.
- The cache can be deleted at any time (view menu "Clear cache...", Preferences > FuzzyFind > Cache); it only needs
  rescanning. Clear cache and Remove profile run as background jobs: they cancel and wait for running scans, delete in a
  safe order (for Remove: password, then cache, then the profile) and abort on the first failure, leaving the profile
  listed so a retry is safe. Open views reload after a cache clear.
- Profile save, delete and selection are persisted first; if persisting fails an error is shown.

## Searching

Type in the search field of the view. Matching is case-insensitive, ignores separators and works on a normalised form,
so `INT2327`, `INT-2327` and `int_2327` are the same. The query is debounced (150 ms by default), runs in the background
and a newer query cancels an older one. Examples (assuming such artifacts exist):

| Query | Finds |
|---|---|
| `getCustomerDetails` | the exact name first |
| `getcust` | names starting with it (`getCustomerDetails`) |
| `details` | matches at a word start inside a name |
| `custdet` | in-order subsequence of letters (`getCustomerDetails`) |
| `ordval` | pieces of one word in any order (`validateOrder`) |
| `INT2327` | `INT-2327`, `int_2327` |
| `com.mycomp` | artifacts in that namespace or whose qualified name contains it |
| `getCustmer` | typo tolerance (1 edit for 4 to 7 characters, 2 for 8 or more) |
| `invoice approve` | several words: each must match somewhere (name, namespace, package, description, type) |

Ranking, highest first: exact name, normalised exact name, exact qualified name, name prefix, word-boundary match,
split-word match, substring, subsequence, namespace match, typo, package, description, type. Filters (type, package,
namespace prefix) are combined with AND; they are filled from the local index. The result limit defaults to 200; the
status line then shows "Showing first N of M matches". Clicking a column header sorts by it; typing returns to relevance
order. Keyboard: Down/Up move between field and table, Ctrl+C / Cmd+C copies the qualified name, Ctrl+Shift+C copies
`package/namespace:name`, Esc clears the field. Details and measurements: [docs/SEARCH.md](docs/SEARCH.md),
[docs/UI.md](docs/UI.md). Folders are not indexed: only items (artifacts) are searchable; their folder path is the Path column.

## Supported artifact types

Status values: **Supported** = confirmed by two or more independent sources; **Partial** = one source; **Assumed** =
implemented from an assumption about response shapes, no source or only a guess; **Unverified** = no evidence; **Not
supported** = not implemented. No row has been verified against a real Integration Server 11.1. "Openable in Designer"
is **Not supported** (no verified opener) for every row (see [docs/DESIGNER-INTEGRATION.md](docs/DESIGNER-INTEGRATION.md)).

| Artifact | Discoverable | Identified by | Metadata | Openable in Designer |
|---|---|---|---|---|
| Package | Supported (`packageList` exists, confirmed by 2+ sources); output fields Assumed | package name | enabled flag, description, version (when present in the response) - Assumed | Not supported |
| Folder (`interface`) | Walked for traversal only, not indexed; node type CONFIRMED from node files | dotted namespace `a.b` | none | Not supported |
| Flow Service (`svc_type=flow`), Java Service (`java`), Adapter Service (`AdapterService`), XSLT Service (`xsltservice`) | Partial: values confirmed from IS generated node files, runtime `getNodeList` strings unverified | `a.b:name` | raw type values, comment and date when present | Not supported |
| Web Service Connector (`flow` + `webservice`), Cloud Service | Partial | `a.b:name` | as above | Not supported |
| Document Type (`record`), Specification (`spec`) | Partial (node file values) | `a.b:name` | as above | Not supported |
| XML Schema (`schema`) | Partial (node file value); Flat File Schema / Dictionary and JSON Schema Unverified | `a.b:name` | as above | Not supported |
| Web Service Descriptor (`webServiceDescriptor`), REST API Descriptor (`restDescriptor`), REST Resource (`restResource`) | Partial (node file values) | `a.b:name` | as above | Not supported |
| Trigger (`webMethods/trigger`) | Listing Partial; trigger report Partial (one source); JMS and broker triggers are one type | `a.b:name` | state attributes `trigger.*` - Unverified fields | Not supported |
| Adapter Connection (`ConnectionData`) | Listing Partial; `listAllResources` Partial (one source) | `a.b:name` | `connection.*` - Unverified fields | Not supported |
| Adapter Notification (`AdapterRuntimeNotification`), Adapter Listener (`AdapterRuntimeListener`) | Partial (node file values) | `a.b:name` | as above | Not supported |
| Scheduled Task | `getUserTaskList` Supported (documentation excerpt); fields Assumed | `schedule:<oid>`, attributed to the package of its service | oid, service, type, state | Not supported |
| Anything else | Unverified | - | shown as a type named after the raw server values (for example `node_type=foo, svc_type=bar` becomes "Foo (bar)"), never as a bare "Unknown"; the raw values (`rawType`, `rawSubType` = service type, `svcSubType`, `nodeSubType`) are kept and shown in Show Details | Not supported |

The type of an item is derived from the combination of node type, service type and service sub type. "Unclassified" is shown only for an
item for which the server reported no type information at all. **Existing indexes** from earlier builds are re-derived at load
time from the stored raw type, so most items get their proper type without a rescan; the service sub type was not stored then, so
web service connectors and similar sub-type-only distinctions appear after the next rescan. **Copy scan trace** contains a type
survey (distinct node type / service type / sub type combinations with counts) and **Copy scan report** a "Type breakdown".

The exact mapping rules (A1 to A11) are in [docs/IS-API.md](docs/IS-API.md) and isolated in
`FuzzyFind/src/org/brlog/fuzzyfind/model/NodeTypeMapping.java` (table with evidence levels in [docs/IS-API.md](docs/IS-API.md)). Unknown type strings never fail a scan.

## Known limitations

- Not verified against a real Integration Server or a running Designer (see [Verification status](#verification-status)).
- **"Open in Designer" does not work:** it is disabled, Enter and double-click show a hint. No public Designer API was
  found. Copy the name and use Designer's own search. An extension point (`org.brlog.fuzzyfind.artifactOpener`) exists
  for a separate opener bundle.
- Manual rescans only; no change tracking, no incremental scan, no per-artifact details (`getNode` is called during scans only for
  items the listing leaves untyped), no paging, no request retries or backoff (only the index file rename is retried), no proxy settings beyond the JVM defaults, no cluster
  handling (schedules list only the contacted node).
- Search works on one server profile at a time (the one selected in the view). Profiles are stored per Eclipse
  workspace (workspace preferences), not shared between workspaces.
- Whether Eclipse secure storage is available and usable inside Designer is unverified.
- Opening an element in Designer (open-element) is unsupported.
- A package that really becomes empty on the server stays Partial until the cache is cleared or the package is excluded.
- "Max parallel scan requests" in the General preferences is advisory; scans are sequential.
- Minimum permissions and exact IS behaviour for restricted accounts are unknown.
- Two Eclipse instances writing the same profile's cache are not supported.
- The cache location is not configurable.
- Search quality for non-Latin names is untested.
- Designer's Eclipse base, Java version and plug-in policies (signing, update site restrictions) are unconfirmed.
- No update site, no signed build, no CI result for a real Eclipse; the GitHub workflow only builds with JDK 17.

## Testing

`mvn -B clean verify` runs the JUnit 5 tests of the fragment `FuzzyFind.tests` with tycho-surefire and no UI harness
(`useUIHarness=false`, `useUIThread=false`). Test classes must be named `*Test`. **187 tests** in 20 test classes, all passing at the time of
writing, cover:

| Area | What |
|---|---|
| Connector (`HttpInvokeConnectorMockServerTest`, `ResponseMapperTest`, `ReadOnlyServiceAllowlistTest`, `TlsVerificationMockServerTest`) | GET only, Basic header, allowlist (write-style services denied), status code mapping, no redirects, size cap, cancellation, response mapping rules, certificate rejection |
| Discovery and scan (`ArtifactDiscovererTest`, `ScanRunnerMockServerTest`, `DefaultScanServiceMockServerTest`) | exclusion, failure policy, partial/failed/cancelled, carry-over, commit or abort, one scan per profile |
| Index (`FileIndexStoreTest`) | atomic commit, corruption and crash fallback, migration, carry-over, 200,000-record load time |
| Search (`FuzzySearchEngineTest`, `SearchPerformanceTest`) | tiers, ordering, filters, highlights, typo tolerance, cancellation, performance on 500,000 synthetic records (asserts only p95 < 1 s) |
| Profiles and security (`ProfilesStoreTest`, `ProfileValidatorTest`, `GeneralSettingsTest`, `SecureStoreCredentialsProviderTest`) | profile codec and store, validation, settings clamping, credential handling without plaintext fallback |
| UI logic (`ViewModelTest`, `DebouncerAndSequencerTest`, `OpenerRegistryTest`) | status texts, ordering, highlight ranges, filter options, debounce and stale-result handling, opener registry |
| Build (`JavaCompatibilityTest`, `ModelSmokeTest`) | class file major version <= 61, model basics |

Important limits of these tests:

- The integration tests talk to an **in-process mock Integration Server** (`MockIsServer`) that serves **invented
  `ASSUMED_*.json` fixtures** written to match the assumptions in `ResponseMapper`. They prove the code is consistent
  with its own assumptions, **not** that a real IS answers that way.
- **No real IS and no live Eclipse workbench were available.** The UI is compiled and code reviewed but **not run**;
  there are no widget tests.
- Timing numbers in the docs were measured on one development machine only.

## Capturing real fixtures and reporting back

To make the plug-in match a real server, please capture read-only responses from a **non-production** Integration
Server with a dedicated account and audit logging enabled. Replace `HOST`, `USER` and `PKG`; `-u USER` makes curl
prompt for the password so it stays out of the shell history.

    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/wm.server.packages/packageList' > packageList.json
    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/wm.server.ns/getNodeList?package=PKG' > getNodeList_PKG_root.json
    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/wm.server.ns/getNodeList?package=PKG&interface=some.folder' > getNodeList_PKG_some.folder.json
    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/wm.server.ns/getNode?name=some.folder:someService' > getNode.json
    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/pub.scheduler/getUserTaskList' > getUserTaskList.json
    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/wm.server.triggers/getTriggerReport' > getTriggerReport.json
    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/wm.art.admin.connection/listAllResources' > listAllResources.json

Also note the HTTP status for a package the account cannot read, for a wrong password (expected 401) and for a missing
service. Redact company data, name the files `REAL_*.json` in the same scheme as the `ASSUMED_*` ones in
`FuzzyFind.tests/src/org/brlog/fuzzyfind/tests/fixtures/`, and report them together with: the Designer version and its
Java version (Help > About > Installation Details > Configuration), whether the plug-in installed, whether the view
and preference pages work, and what the scan report in the status line tooltip says. Do not post passwords, host names
you consider private, or unredacted data.

There is **no "Copy diagnostics" option** in this version. Useful information that does exist: the status line tooltip
(failed packages and error lines of the last scan), the inline message line, and the Eclipse log
(Window > Show View > Error Log, or `<workspace>/.metadata/.log`), where messages are credential-scrubbed.

## Further documentation

| File | Content |
|---|---|
| [BUILD.md](BUILD.md) | Build details, modules, Java 17 rule |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Modules, interface contract, safety rules |
| [docs/IS-API.md](docs/IS-API.md) | Services used, evidence, assumptions, allowlist, failure semantics |
| [docs/INDEX-FORMAT.md](docs/INDEX-FORMAT.md) | Cache layout, commit protocol, file format |
| [docs/SEARCH.md](docs/SEARCH.md) | Normalisation, scoring tiers, performance |
| [docs/UI.md](docs/UI.md) | View, preferences, keyboard, storage |
| [docs/DESIGNER-INTEGRATION.md](docs/DESIGNER-INTEGRATION.md) | Why "Open in Designer" is absent and the opener extension point |

## License

MIT, see [LICENSE](LICENSE). Parts of the build setup and some structural patterns are adapted from the MIT licensed
VerticalTabs project by Lukasz Pegiel (Tycho build structure, target definition, p2 repository and feature layout,
`tools/check-bytecode.sh`, the Java 17 compiler settings, and the general view/preference-page patterns; no VerticalTabs
source text or identifiers are used). Details are in [NOTICE](NOTICE).
