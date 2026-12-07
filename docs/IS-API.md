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
(merged), or a map name->node; name under `node_nsName|nsName|qualifiedName|fullName|node_name|name`. A4 type under
`node_type|nodeType|type`, service sub type under `svc_type|svcType|serviceType|service_type`; raw strings are kept in
`extra("rawType")` / `extra("rawSubType")`. A5 type strings (normalised, case/punctuation ignored): interface/folder -> FOLDER;
service+flow/java/adapter -> SERVICE_FLOW/JAVA/ADAPTER, plain service/webService/xslt -> SERVICE_OTHER; record/documentType ->
DOCUMENT_TYPE; specification; xmlSchema/schema/flatFileSchema/jsonSchema; trigger/jmsTrigger -> TRIGGER;
adapterConnection, adapterNotification; anything else -> UNKNOWN. A6 comment under `node_comment|comment|description|desc`,
last modified under `lastModified|node_lastmodified|modified|timestamp|lastChanged` (epoch seconds, millis or ISO-8601).
A7 error documents: `$error` (or a string `error` without list keys); wording about access/permission/ACL/authoriz/denied ->
FORBIDDEN, else PROTOCOL. A8-A10 trigger report, adapter connection list (`resourceDomainValues[].values[]`), scheduler
(`tasks|extTasks`) shapes. A11 relative names are joined to the listed namespace. A12 a syntactically valid body of unknown shape (a non-empty
object without any known list key, a JSON scalar; typical for proxy or login pages that answer 200) is a PROTOCOL error,
never an empty list; only `{}`, `[]` and an explicit empty list mean "nothing here". Guard against servers that ignore
the `interface` parameter: a folder listing identical (kind + short names, two or more entries) to the listing of one of
its ancestors is not descended into; the folder is recorded as unreadable and the package is PARTIAL. Also assumed: HTTP 404 for a missing service
(mapped to UNSUPPORTED), 401 bad credentials, 403 ACL denial; UTF-8 bodies; one level per `getNodeList` call.

Not done (deliberately): no per-node `getNode` calls during scans (expensive; descriptions/dates only when the listing has
them), no paging (none found), no retries/backoff, no proxy configuration beyond the JVM default, no cluster handling
(scheduler lists only the contacted node).

## Allowlist (`ReadOnlyServiceAllowlist`, exact names, compile-time constant)

`pub.scheduler:getUserTaskList`, `wm.art.admin.connection:listAllResources`, `wm.server.ns:getNode`,
`wm.server.ns:getNodeList`, `wm.server.packages:packageList`, `wm.server.triggers:getTriggerReport`.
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
into the new generation. Only SUCCESS/PARTIAL are committed.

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
