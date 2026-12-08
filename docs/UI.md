# FuzzyFind UI

Status: the UI is **compiled and code reviewed, but has NOT been run in a live Eclipse workbench**. SWT-free logic
(`ui.model`, `ui.open`, `prefs`, `security`) is unit tested; widgets are not.

## View: Window > Show View > FuzzyFind

1. Server row: profile combo, **Test connection** (read-only request, result shown inline, no credentials in the
   text), **Manage profiles...** (opens Preferences > FuzzyFind > Servers).
2. Search row: search field (clear icon; Esc clears), Type filter (types are taken from the index, incl. types named after unmapped raw server values), Package filter, Namespace prefix (editable, offers
   top-level namespaces). All filter values come from the local index; no server calls.
3. Inline message line (errors/warnings/info; also written to the Eclipse log, scrubbed).
4. Results table (virtual), columns in this order: **Package**, **Type** (icon + text), **Name** (matching characters
   bold), **Path**. There is no Description column (descriptions are still indexed, searched and shown in the details
   dialog and tooltip; an old "show description" preference is ignored). Path is the folder path of the item
   relative to its package with `/` separators (`a.b.c:svc` shows `a/b/c`; an item at the package root shows `/`).
   Match highlighting in Path is drawn only when the match offsets map onto it. Folders are not items: they are
   never listed, counted, offered in the Type filter, or shown in details (they may still exist in an index written by an older build).
   View menu and the results context menu also offer **Copy scan trace** (request trace of the last scan of the selected
   server, next to **Copy scan report**; a message is shown when no scan ran in this session). The trace holds a type survey
   (distinct node type / service type / sub type combinations with counts); the report holds a "Type breakdown" (type: count).
5. Status line: connection state, `Indexed: N items` (folders excluded), last scan time, last scan status
   (Success / Partial (N packages failed) / Failed / Cancelled). A Partial or Failed scan adds a coloured
   `!! SCAN PARTIAL: N problems - hover for details, View menu > Copy scan report` part; the tooltip shows the total
   count and the first 20 problem lines. **Copy scan report** (view menu and results context menu) puts the full
   report (status, counts, timestamps, every package result, skipped package and error; credential-scrubbed) on the
   clipboard for bug reports. During a scan the line shows current package and counts plus a progress bar.

Empty states: "No servers configured...", "No index yet. Choose a server and click Rescan.", "No matching artifacts.".
Search always runs against the local cache, also when the server is unreachable.

## Behaviour

- Typing is debounced (default 150 ms). Each query runs in a background job with a cancellation token; a newer query
  cancels the older one and a result is only shown if its ticket is still current. Enter in the field searches now.
- Ranking is the engine's relevance order. Clicking a header sorts by that column (ascending, descending, back to
  relevance on the third click); typing a new query returns to relevance order.
- Result limit comes from preferences (default 200); the status line shows "Showing first N of M matches".
- Toolbar: **Rescan** becomes **Cancel Scan** while a scan runs. View menu: Preferences..., Clear cache... (confirms).
- Scans are read-only towards the server and replace the index only on success or partial success.

## Keyboard

| Keys | Action |
|---|---|
| Down (in search field) | move into the results table |
| Up (on first row) | back to the search field |
| Enter / double-click | open; if nothing can open it, copies the qualified name and says how to configure / diagnose |
| Ctrl+C (Cmd+C) | copy fully qualified name(s) |
| Ctrl+Shift+C | copy path `relative/path/name` (just `name` at the package root) |
| Esc (search field) | clear the search |

## Context menu

Open in Designer (enabled only if an opener can open the record: an extension contribution, a matching workspace
resource, or a configured command; all UNVERIFIED against a real Designer, see DESIGNER-INTEGRATION.md),
Copy Qualified Name (`ns.sub:name`), Copy Path (`relative/path/name`), Show Details (package, type, name, path, then all
indexed metadata, including the raw `rawType`, `rawSubType`, `svcSubType`, `nodeSubType` values), Copy scan report, Rescan this server.

## Preferences (Window > Preferences > FuzzyFind)

- **General**: result limit (200), search delay (150 ms), default type filter, highlight
  matches, max parallel scan requests (advisory, default 1), default timeouts for new servers, **Resolve unclassified
  types with extra requests** (default on) with **Max extra type requests per scan** (default 20,000). While types
  are resolved the status line reads "... Resolving types (n/N)".
- **Exclusions**: list of regular expressions (Add... / Edit... with inline validation / Remove / Up / Down, a check box per
  entry). A package whose whole name matches an enabled entry is neither scanned nor cached; match is case-sensitive,
  `(?i)` makes an entry case-insensitive (examples `Wm.*`, `.*Test`, `(?i)^zz.*`). Test area: a package name field shows
  the matching entries; a server combo shows "Would exclude N of M packages" and the list of excluded names from the local
  index (no server calls); patterns that exceed the match budget show a warning. **Purge excluded packages from cache now...**
  saves the list and removes the artifacts of excluded packages from the cache of all servers in a background job
  (servers with a running scan are skipped and reported). The search view hides excluded packages at once (results, Package
  filter, `Indexed: N items`) and refreshes when preferences or a profile's exclusion list change.
- **Servers**: table plus Add / Edit / Remove. Fields: name, protocol, host, port, user, password, excluded packages,
  connect/read timeout. **Test connection** is NOT on this page: it is a button in the Add/Edit profile dialog (tests the
  values typed there, including an unsaved password) and in the search view (tests the selected server). Both run in a
  job and show the result without credentials. http with a user or
  password shows a warning but is never blocked. Remove runs in a background job: it cancels and waits for a running scan of that server, then deletes the stored
  password, the cached index and finally the profile; the first failure aborts with the profile still listed (retry
  is safe) and the problem is shown on the page.
- **Cache**: read-only cache location and Clear cache (configurable location is out of scope). Clearing (here and in the
  view menu) runs in a job: running scans are cancelled and awaited, the index stores delete under their lock, and
  every open FuzzyFind view drops its in-memory index and reloads.

## Storage

- Profiles: non-secret fields in one versioned text document in the plug-in's instance preferences
  (`profiles.document`, `ProfileCodec`). The last selected profile is stored with it.
- Passwords: Eclipse secure storage, node `/org.brlog.fuzzyfind/<profileId>`, key `password`, stored encrypted. If
  secure storage is locked or the master password prompt is cancelled the user sees a message; there is no plaintext
  fallback. Caveat: the Equinox API takes a `String`, so the password exists briefly as a String inside the backend and
  in the dialog's text field.
- Index cache: `<plug-in state location>/index/<profileId>/...` (owned by the index module).

## Code map

`org.brlog.fuzzyfind.FuzzyFindServices` is the only place that constructs implementations. `ui.model` holds SWT-free
logic (debouncer, query sequencer, highlight ranges, ordering, status text, filter options, formatting, icon keys).
`ui.open` holds the opener interface, registry, extension loader and the built-in workspace-resource and
configured-command openers; `ui.probe` builds the "Copy Designer integration report" text (view menu action).
Preferences > FuzzyFind > Designer integration holds the optional command id, parameter id and view id. Icons are generated by `tools/gen-icons.py`.
