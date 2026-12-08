# Opening artifacts in Designer: status and extension point

## Status: built-in openers exist, NOT verified against a real Designer

The research report found **no documented public API** to open or reveal an Integration Server element in webMethods
Designer / Service Designer, and Designer was not available when this was written. Everything below is therefore a
mechanism the user can supply facts to, not a confirmed integration. Still UNVERIFIED (no source found):

- Designer bundle symbolic names (`com.softwareag.*`, `com.wm.*` are guesses, not evidence)
- Ids of the Package Navigator view, the perspective and the editors
- Any command, handler or service that navigates to a node by qualified name
- Whether Designer mirrors IS packages as workspace projects, and with what folder layout
- Whether Designer's Eclipse base accepts this plug-in (Designer 11.1 is probably Eclipse 4.25 / Java 17: PARTIAL evidence)

What FuzzyFind does now, in this order (the first opener that says it can open the record wins):

1. Openers contributed through the extension point (below).
2. **Workspace resource opener** (built in, layout is a guess): looks in the Eclipse workspace for a project named after
   the package, or any project with a folder named after the package, then one folder per namespace part, then a folder
   named after the element (`ns.sub:name` gives `<package>/ns/sub/name`). Tries `node.ndf`, then `flow.xml` in that
   folder (opened with the file's default editor via `IDE.openEditor`), then the folder itself (shown and selected in
   the Project Explorer). Applies only if such a resource exists. Idea taken from how VerticalTabs reopens Designer
   editors from workspace files; **not verified**.
3. **Configured command opener** (built in): runs the Eclipse command the user set in Preferences > FuzzyFind >
   Designer integration (command id, optional parameter id that receives `ns.sub:name`, optional view id shown first).
   Inactive while no command id is set. The result of the command is not verified, only that it ran without an
   exception; expected failures (not defined, not enabled, not handled, unknown parameter) are shown inline.

If none applies, "Open in Designer" is disabled in the context menu. Enter / double-click then still copies the
qualified name to the clipboard and shows "Name copied to clipboard - paste it into Designer's Open Integration Server
Element dialog." plus the reason (including the name of the report action and where to configure the opener). The name
is also copied whenever the configured command runs, as a fallback.

## What you must paste back (to make this real)

Install the plug-in in webMethods Designer, connect to an IS package, and run view menu > **Copy Designer integration
report**. Paste the whole text into a message. It contains only (credentials and your user name / home path are
scrubbed): product id, platform version, bundles whose id/vendor/name suggests webMethods / Software AG / IBM / wm (id,
version, state), all view / perspective / editor ids and names, commands matching open / go / navigate / find / element /
node / service / package / integration / wm / softwareag with their key bindings, extension points defined or extended
by those bundles, workspace project names and natures, and a names-only layout sample (2 levels, up to 3 folders per
project) with the default editor id per file. Also tell us, from Designer itself, which action opens an element by name
(menu path, and its key binding if any). With that the ids can be entered in the preference page or, if Designer has no
command, a verified `ArtifactOpener` can be written.

The report is heuristic: "go" / "wm" match only as whole words, bundles from `com.ibm.icu` are ignored, lists are capped
at 3000 lines per section, and sections that failed to collect are listed at the end.

## Extension point

`org.brlog.fuzzyfind.artifactOpener` (schema: `FuzzyFind/schema/artifactOpener.exsd`)

```xml
<extension point="org.brlog.fuzzyfind.artifactOpener">
   <opener class="com.example.designer.DesignerOpener"
           types="service.flow,service.java,document.type"/>
</extension>
```

- `class`: implements `org.brlog.fuzzyfind.ui.open.ArtifactOpener` (`canOpen(ArtifactRecord)`, `open(ArtifactRecord)`),
  public no-argument constructor. `org.brlog.fuzzyfind.ui.open` is an exported package.
- `types`: optional comma separated `ArtifactType` ids; empty or `*` means all types. Unknown/other types are never
  offered to the opener.
- The first contribution whose `canOpen` is true wins. Exceptions from a contribution are contained. `open` returns an
  `OpenResult`: `opened()` or `unsupported(message)`; the message is shown inline.
- `ArtifactRecord.id()` gives profile id, package name and the IS qualified name (`ns.sub:name`) a Designer-specific
  opener needs to locate the node.

## How a Designer-specific opener could be added once ids are known

1. Install Designer, open Help > About > Installation Details > Plug-ins and note the bundle ids; read the `plugin.xml`
   of the Package Navigator / editor bundles (extension points `org.eclipse.ui.views`, `org.eclipse.ui.editors`,
   `org.eclipse.ui.commands`) to find the view, editor and any "open/reveal" command ids. Record them here with the
   Designer version as evidence.
2. Create a separate bundle (so FuzzyFind keeps no hard dependency on Designer) that requires the Designer bundles
   optionally, implements `ArtifactOpener` and contributes it through the extension point above.
3. Command-based variant: if Designer exposes a command (for example an "Open"/"Go to" command in
   `org.eclipse.ui.commands` that accepts a node name parameter), the opener can call it through
   `IHandlerService.executeCommand(ParameterizedCommand, event)` using `PlatformUI.getWorkbench()`. The command id and
   parameter names must come from Designer's `plugin.xml`; do not guess them. If the command is not defined
   (`NotDefinedException`) return `OpenResult.unsupported(...)`.
4. A reflective variant (`Class.forName` on Designer classes) is acceptable only for classes seen in the installed
   Designer jars and must degrade to `unsupported` on any `ReflectiveOperationException`.
5. Test against a real Designer. Until then it must be described as unverified.
