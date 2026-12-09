# Integration Server API used by FuzzyFind

Status: **no live Integration Server was available.** Everything below comes from a web research pass (forum threads and one
open-source client, `cpoder/wm-mcp-server`); the official reference pages could not be fetched. All tests are against an
in-process MOCK server with INVENTED fixtures (`FuzzyFind.tests/src/org/brlog/fuzzyfind/tests/fixtures/ASSUMED_*`). Nothing
here has been verified against IS 11.1. The `wm.server.*` and `wm.art.*` services are undocumented internal WmRoot/WmART
services and may change between versions; only `pub.*` services are public.

## Confirmed vs assumed

| Item | Evidence |
|---|---|
| URL `http(s)://host:port/invoke/<folder>/<service>`, case sensitive; `folder:service` also accepted | CONFIRMED ([URL clients use](https://documentation.softwareag.com/webmethods/compendiums/v10-3/C_DevOps/devOps_compendium/esb.client.browser.url.html), wm-mcp-server [namespace.rs](https://raw.githubusercontent.com/cpoder/wm-mcp-server/main/mcp-server-rs/src/client/namespace.rs), [packages.rs](https://raw.githubusercontent.com/cpoder/wm-mcp-server/main/mcp-server-rs/src/client/packages.rs)). FuzzyFind uses the slash form. |
| HTTP Basic auth | CONFIRMED ([wm-is-client](https://github.com/SoftwareAG/wm-is-client), [mod.rs](https://raw.githubusercontent.com/cpoder/wm-mcp-server/main/mcp-server-rs/src/client/mod.rs)) |
| `Accept: application/json` yields JSON | CONFIRMED ([Controlling JSON Output](https://documentation.softwareag.com/webmethods/compendiums/v10-7/C_API_Management/api-mgmt-comp/co-json_output.html), wm-mcp-server) |
| GET with query parameters for simple string inputs | CONFIRMED (wm-mcp-server) |
| Error body `$error` / `$errorType` | CONFIRMED (wm-mcp-server `describe_http_error`) |
| Services `wm.server.packages:packageList`, `wm.server.ns:getNodeList` (params `package`, `interface`), `wm.server.ns:getNode` (param `name`) exist | CONFIRMED by 2+ sources ([IBM thread](https://community.ibm.com/community/user/discussion/is-there-a-way-to-list-the-elements-of-a-package-processesdocuments-else), [getNode thread](https://community.ibm.com/community/user/discussion/where-is-wmservernsgetnode-out), wm-mcp-server) |
| `pub.scheduler:getUserTaskList` | CONFIRMED by doc search excerpt ([Viewing scheduled user tasks](https://documentation.softwareag.com/webmethods/compendiums/v10-11/C_API_Management/api-mgmt-comp/to-schedule_services_5.html)) |
| `wm.server.triggers:getTriggerReport`, `wm.art.admin.connection:listAllResources` | PARTIAL (one source: wm-mcp-server [triggers.rs](https://raw.githubusercontent.com/cpoder/wm-mcp-server/main/mcp-server-rs/src/client/triggers.rs), [adapters.rs](https://raw.githubusercontent.com/cpoder/wm-mcp-server/main/mcp-server-rs/src/client/adapters.rs)) |
| Output field names and node type strings of all of the above | UNVERIFIED (see assumptions) |
| Side-effect freedom of these services | UNVERIFIED (read-style by name only) |
| Minimum ACL/group of a read-only account; behaviour for unreadable packages | UNVERIFIED |
| TLS default port 5543 | UNVERIFIED (from the model defaults) |

## Assumptions (all isolated in `connector/ResponseMapper.java`)

A1 package list = array, or object with array under `packages|packageList|package|list|value|items`; items are strings or
objects with name under `name|packageName|package|pkg|pkgName`. A2 flags `enabled|isEnabled|status` (missing = enabled),
`version|packageVersion`, description/comment. A3 node list = arrays under `nodeList|nodes|node|children|ifc|ifcs|interfaces|folders|services|documents|list|items|results`
(merged), or a map name->node; name under `node_nsName|nsName|qualifiedName|fullName|node_name|name`. A4 type fields (case and underscores ignored, object values unwrapped): node type `node_type|nodeType` (else plain `type`),
service type `svc_type|svcType|serviceType`, service sub type `svc_subtype|svcSubType`, node sub type `node_subtype|nodeSubType|subType`;
raw strings are kept in `extra`: `rawType`, `rawSubType` (= service type, legacy key name), `svcSubType`, `nodeSubType`.
A5 the type is derived from the COMBINATION of these values by `model/NodeTypeMapping` (table below); the old
"anything else -> UNKNOWN" is gone. A6 comment under `node_comment|comment|description|desc`,
last modified under `lastModified|node_lastmodified|modified|timestamp|lastChanged` (epoch seconds, millis or ISO-8601).
A7 error documents: `$error` (or a string `error` without list keys); wording about access/permission/ACL/authoriz/denied ->
FORBIDDEN, else PROTOCOL. A8-A10 trigger report, adapter connection list (`resourceDomainValues[].values[]`), scheduler
(`tasks|extTasks`) shapes. A11 relative names are joined to the listed namespace (a short child name is joined as `parent.name` for folders and
`parent:name` for leaves unless it already starts with `parent.`; a value from a fully-qualified key such as `node_nsName`
that contains a dot is trusted as is; a short child named exactly like its parent is a child, not the parent itself).
A12 a syntactically valid body of unknown shape (a non-empty
object without any known list key, a JSON scalar; typical for proxy or login pages that answer 200) is a PROTOCOL error,
never an empty list; only `{}`, `[]` and an explicit empty list mean "nothing here". Also assumed: HTTP 404 for a missing service
(mapped to UNSUPPORTED), 401 bad credentials, 403 ACL denial; UTF-8 bodies; one level per `getNodeList` call (the walk recurses, see A13).

Type resolution: `getNode` IS called, but only for items whose listing entry carries no type value at all (see "Resolving
types" below); other per-node calls are not made (expensive; descriptions/dates only when the listing has
them), no paging (none found), no retries/backoff, no proxy configuration beyond the JVM default, no cluster handling
(scheduler lists only the contacted node).

### Folder recursion and the nested-contents bug (assumptions A13-A17, ALL UNVERIFIED against a real 11.1)

Symptom reported on a real IS 11.1: all packages found, but only the top-level entries (mostly folders) of each package.
`wm.server.ns:getNodeList` takes only `package` and `interface` (no recursion flag), so FuzzyFind walks the tree: one call
per folder, passing that folder's own fully-qualified dotted name (the entry's `node_nsName`, no package prefix, no colon)
as `interface`, down to the leaves.

- A13 recursion parameter: `interface=<folder's own qualified name>`, same `package`. Root = no `interface`.
- A14 folder = type `interface` (also `folder`, `ifc`, `namespace`, any value containing "interface" or "folder", also when
  the type is an object such as `{"name":"interface"}`); an entry with no type at all and no ':' in its name is also treated
  as a folder (every leaf name is `folder:name`). Every other type is an ITEM; unmapped types become dynamic types (see "Type mapping") with the raw values kept.
- A15 two field-name styles are accepted at runtime: the style of the one recursing client we know (`node_nsName`, `node_type`,
  `svc_type`, `node_pkg`, fully qualified) and the declared WmRoot output (`name`, `package`, `nodeType`, `svcType`,
  `svcSubType`, `LOCK_STATUS`, name possibly short). Fixtures `ASSUMED_getNodeList_PkgR_*` (runtime style, 4 levels) and
  `ASSUMED_getNodeList_PkgD_*` (declared style) mirror them. Which style a real 11.1 uses is unverified.
- A16 repeated-listing guard (conservative): only when the answer for a folder is byte-for-byte identical (digest of the
  body) to that of the package root or one of its ancestors, has at least two entries, and the requested folder differs.
  Siblings are never compared. Then the folder is requested ONCE more with its short name as `interface` (children are
  still resolved against the full namespace); if that is still an ancestor's listing the folder is skipped and recorded
  (package PARTIAL, "listing identical to its parent's").
- A17 fallback `wm.server.packages:packageInfo` (input `package`, output flat `services` string[] of `a.b:svc`): used when the
  walk of a package finds no item at all, or the guard fired. The services found there and not already walked are added
  (type `service.other`, `source=packageInfo`, namespace derived from the name) and the package is PARTIAL with the message
  "package contents derived from packageInfo; document types and other non-service items may be missing"; previously indexed
  non-service items of that package are kept. If packageInfo fails, is not found (404) or adds nothing, the status is
  unchanged; the fallback never fails a scan. One extra request is made for every package whose walk yields zero items.

Folders are traversal-only: they are NOT written to the index and not counted anywhere (records read, progress,
`ScanReport` totals). The index holds per item: package, type, name, qualified name, namespace (dotted folder path relative
to the package root), description when available. Indexes written by older builds may still hold FOLDER records; they are
ignored when old data is carried over and replaced by the next scan.

### Scan trace (diagnostics)

Every scan keeps an in-memory request trace (`connector/ScanTrace`; last scan per profile, also for failed scans; lost when
the workbench closes): service, parameters (package/interface only), HTTP status, body bytes, elapsed ms, mapped
item/folder counts and a body sample of at most 1500 characters for the first 6 distinct (service, parameter-names) shapes
plus (up to 40) for answers with zero items, protocol errors and non-2xx statuses. Bodies are scrubbed
(`CredentialScrubber`) and the word "authorization" is removed; the total is bounded to 200 KB (overflow is counted).
View menu / results context menu **Copy scan trace** copies it. Send it to settle which assumptions above hold.

## Allowlist (`ReadOnlyServiceAllowlist`, exact names, compile-time constant)

`pub.scheduler:getUserTaskList`, `wm.art.admin.connection:listAllResources`, `wm.server.ns:getNode`,
`wm.server.ns:getNodeList`, `wm.server.packages:packageInfo` (fallback listing of a package's services), `wm.server.packages:packageList`,
`wm.server.triggers:getTriggerReport`.
Only GET is sent. Redirects are never followed, TLS uses the JVM trust store and host name verification unchanged, the
password `char[]` is read per request and zeroed (the derived Base64 header `String` lives until GC), responses are capped at 8 MiB. One `HttpClient` + daemon executor per connector, closed after every scan and connection test (JDK 17 has no `HttpClient.close()`; its selector thread and idle connections go away with the client object). `ReadOnlyServiceAllowlistTest` asserts that
putNode/makeNode/deleteNode/lockNode/unLockNode/packageDelete/packageInstall etc. are denied and that no name contains a
write-like verb.

## Artifact support matrix

| Artifact | Service | Identifier | Metadata | Openable in Designer |
|---|---|---|---|---|
| Package | packageList | name | enabled, description, version (if present) | unknown |
| Folder | getNodeList | `a.b` | none | unknown |
| Flow/Java/adapter/other service | getNodeList | `a.b:name` | rawType, comment/date if present | unknown |
| Document type, specification, schemas | getNodeList | `a.b:name` | as above | unknown |
| Trigger | getNodeList + getTriggerReport | `a.b:name` | state attributes `trigger.*` | unknown |
| Adapter connection | getNodeList + listAllResources | `a.b:name` | `connection.*` | unknown |
| Adapter service / notification | getNodeList | `a.b:name` | as above | unknown |
| Scheduled task | getUserTaskList | `schedule:<oid>` in the package of its service | oid, service, type, state | unknown |

Enrichment listings (triggers, schedules, connections) are optional: failure is reported in `ScanReport.errors()` as
"Unavailable (not indexed): ..." and never fails a package. Tasks whose service is not in a scanned package are not indexed.

## Scan failure semantics

Per-folder failure of any kind except AUTH/TLS (FORBIDDEN, TIMEOUT, PROTOCOL, UNSUPPORTED, NETWORK): folder skipped, package PARTIAL; 25 skipped folders or an unreadable package root: package FAILED. Hitting the depth (64) or artifact (500,000) limit: PARTIAL. If every package FAILED the scan is FAILED, otherwise any PARTIAL/FAILED package makes it PARTIAL. AUTH or TLS
anywhere, or 3 consecutive NETWORK-failed packages: scan FAILED. Zero packages returned: FAILED. The index contract has no
carry-over call, so the scan copies the previous artifacts of FAILED packages (and of skipped subtrees of PARTIAL packages)
into the new generation. Only SUCCESS/PARTIAL are committed. Packages excluded by the profile list or a global regex
are NOT in this carry-over: they get no request, are not written and their previous artifacts are dropped; packages that
are merely disabled on the server keep theirs (`ScanReport.excludedPackages()` versus `skippedPackages()`).

### Resolving types with getNode (assumption A18, UNVERIFIED against a live server)

`getNodeList` may report no `nodeType`/`svcType` for an item (observed on IS 11.1 for document types: shown as
"Unclassified"). For exactly those items the scan calls the read-only `wm.server.ns:getNode?name=<ns:name>` (sequential,
cancellable, at most `maxTypeRequests` per scan, default 20,000; results of the previous index are reused; after 10
failures in a row the scan stops asking). The answer is read tolerantly: the node object may be nested under `node` or be
the top-level object, with the `node.ndf` key spelling (`node_type`, `svc_type`, `svc_subtype`, `node_subtype`; research
note: `node_type=record` document type, `schema`, `webServiceDescriptor`, services via `svc_type`), and goes through the same
`NodeTypeMapping`. A failure, a 404/UNSUPPORTED answer or an answer without type values leaves the item Unclassified and
counts it in the report ("N items could not be classified"); no type is ever guessed from the item's name. The scan trace
records the request shape, the first answer's body and a survey of the type combinations seen in `getNode` answers.

## Capturing real fixtures (read-only)

Use a non-production IS, a dedicated account and audit logging. Replace host/user.

    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/wm.server.packages/packageList' > packageList.json
    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/wm.server.ns/getNodeList?package=PKG' > getNodeList_PKG_root.json
    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/wm.server.ns/getNodeList?package=PKG&interface=some.folder' > getNodeList_PKG_some.folder.json
    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/wm.server.ns/getNode?name=some.folder:someService' > getNode.json
    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/pub.scheduler/getUserTaskList' > getUserTaskList.json
    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/wm.server.triggers/getTriggerReport' > getTriggerReport.json
    curl -sS -u USER -H 'Accept: application/json' 'http://HOST:5555/invoke/wm.art.admin.connection/listAllResources' > listAllResources.json

Also capture: the HTTP status for a package the account cannot read, for a wrong password (expect 401) and for a missing
service. Redact data, copy the files into `FuzzyFind.tests/.../fixtures/` as `REAL_*.json` (same naming scheme), and adjust
`ResponseMapper` where the real shapes differ. The `-u USER` form prompts for the password so it stays out of shell history.


## Type mapping (NodeTypeMapping)

`wm.server.ns:getNodeList` returns per node exactly `name, package, nodeType, LOCK_STATUS, svcType, svcSubType` (CONFIRMED: its
declared output in the WmRoot package, github.com/Codadilupo/SAG, `WmRoot/ns/wm/server/ns/getNodeList/node.ndf`). `getNode`
uses the `node.ndf` spelling (`node_type`, `node_subtype`, `svc_type`, `svc_subtype`). The VALUES below come from IS generated
`node.ndf` files (2400+ files of Codadilupo/SAG, Permafrost/Tundra, IBM/WxMCPServer, cpoder/wmscript and others); whether
`getNodeList` returns the identical strings at runtime is unverified (no real server was available). Matching ignores case and
non-alphanumerics. Evidence: CONFIRMED = seen in IS generated node files / IS signatures; PARTIAL = third party or derived;
UNVERIFIED = tolerance guess.

Precedence: 1 folder node types; 2 exact specific node type; 3 empty node type or `service`: by service type + sub type
(a sub type naming an adapter notification overrides; `flow` + `webservice` is a web service connector); 4 keyword fragments of an
unknown node type; 5 recognised service type next to an unknown node type; 6 dynamic type; `UNKNOWN` ("Unclassified") only when the
server reported no type information (values `unknown` / `default` count as no information).

| Raw values | Type (display name) | Evidence |
|---|---|---|
| node_type `interface` | Folder (not indexed) | CONFIRMED |
| node_type `record` | Document Type | CONFIRMED |
| node_type `schema` | XML Schema (sub type flatfile / json refine it) | CONFIRMED (schema); UNVERIFIED (kinds) |
| node_type `webServiceDescriptor` | Web Service Descriptor (provider and consumer) | CONFIRMED |
| node_type `restDescriptor` (sub type `openAPIProvider`) | REST API Descriptor | CONFIRMED |
| node_type `restResource` | REST Resource | CONFIRMED |
| node_type `ConnectionData` | Adapter Connection | CONFIRMED |
| node_type `AdapterRuntimeNotification` | Adapter Notification (polling and listener notifications) | CONFIRMED |
| node_type `AdapterRuntimeListener` | Adapter Listener | CONFIRMED |
| node_type `webMethods/trigger` (trigger_type `broker-trigger` / `jms-trigger` is not in the listing) | Trigger | CONFIRMED |
| node_type `trigger` | Trigger | PARTIAL |
| svc_type `flow` (sub type `default` / `unknown`) | Flow Service | CONFIRMED |
| svc_type `flow` + sub type `webservice` | Web Service Connector | PARTIAL |
| svc_type `java` | Java Service | CONFIRMED |
| svc_type `AdapterService` (node_type `service`) | Adapter Service | CONFIRMED |
| svc_type `spec` | Specification | CONFIRMED |
| svc_type `xsltservice` | XSLT Service | CONFIRMED |
| svc_type `CloudService` | Cloud Service | PARTIAL |
| svc_type `c` / `cservice`, node_type `service` without svc_type | Service | UNVERIFIED |
| svc_subtype `AdapterNotification` (any svc_type) | Adapter Notification | UNVERIFIED |
| flat file schema / dictionary node types | Flat File Schema / Flat File Dictionary | UNVERIFIED (only seen as `advancedSearch` type strings in an IBM sample) |
| JSON schema, `restV2` sub types, JMS vs broker trigger | JSON Schema / (no effect) / (not distinguishable) | UNVERIFIED |
| anything else | dynamic type | n/a |

Dynamic types: id `other:<node_type>|<svc_type>|<svc_subtype>|<node_subtype>` (bounded, `%`/`|` escaped), display name = humanised
raw values: `node_type=foo, svc_type=bar` gives `Foo (bar)`; `node_type=service, svc_type=wmscript` gives `Service (wmscript)`.
They need no registration: `ArtifactType.of(id)` rebuilds the display name, so the index file format is unchanged and the
name survives a restart. They appear in the Type filter like any other type. Indexes written by the previous build are
re-derived at load time from the stored `rawType` / `rawSubType`; their sub type (`svcSubType`) was not stored, so web service
connectors show as Flow Service and sub-type-only distinctions appear only after a rescan.

Scan trace: the first listing that contains items gets a "type survey": every distinct `(node_type, svc_type, svc_subtype)`
combination with its count and resulting type, plus the distinct sets of item key names (this settles the case where the
server uses other key names than assumed). Scan report: "Type breakdown" lines (type: count, dynamic and unclassified counts).

Sources: github.com/Codadilupo/SAG; github.com/IBM/WxMCPServer; github.com/Permafrost/Tundra; github.com/cpoder/wmscript;
github.com/theo-ezell-ibm-1/WxCloudReadinessAnalyzer (`util/lookupAssetType`); github.com/MarcFriedhoff/JMSDemo (trigger node_type);
IBM community "find whether the given service name is flow service or java service" (svc_type java / flow).

## Network behaviour

The connector uses the JDK `HttpClient` with the default `ProxySelector` (no explicit `.proxy(...)`), never follows redirects
and talks only to the configured server. See [SECURITY.md](SECURITY.md).
