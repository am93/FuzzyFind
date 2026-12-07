# FuzzyFind UI

Status: the UI is **compiled and code reviewed, but has NOT been run in a live Eclipse workbench**. SWT-free logic
(`ui.model`, `ui.open`, `prefs`, `security`) is unit tested; widgets are not.

## View: Window > Show View > FuzzyFind

1. Server row: profile combo, **Test connection** (read-only request, result shown inline, no credentials in the
   text), **Manage profiles...** (opens Preferences > FuzzyFind > Servers).
2. Search row: search field (clear icon; Esc clears), Type filter, Package filter, Namespace prefix (editable, offers
   top-level namespaces). All filter values come from the local index; no server calls.
3. Inline message line (errors/warnings/info; also written to the Eclipse log, scrubbed).
4. Results table (virtual): Name (matching characters bold), Type (icon + text), Package, Namespace / path,
   Description (can be hidden in preferences).
5. Status line: connection state, artifact count, last scan time, last scan status
   (Success / Partial (N packages failed) / Failed / Cancelled); tooltip lists failed packages and errors. During a scan
   it shows current package and counts plus a progress bar.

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
| Enter / double-click | open (reports "not available" without an opener contribution) |
| Ctrl+C (Cmd+C) | copy fully qualified name(s) |
| Ctrl+Shift+C | copy path `package/namespace:name` |
| Esc (search field) | clear the search |

## Context menu

Open in Designer (enabled only if an opener contribution can open the record; see DESIGNER-INTEGRATION.md),
Copy Qualified Name, Copy Path, Show Details (all indexed metadata), Rescan this server.

## Preferences (Window > Preferences > FuzzyFind)

- **General**: result limit (200), search delay (150 ms), default type filter, show description column, highlight
  matches, max parallel scan requests (advisory, default 1), default timeouts for new servers.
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
`ui.open` holds the opener interface, registry and extension loader. Icons are generated by `tools/gen-icons.py`.
