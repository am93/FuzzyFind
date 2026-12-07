# Opening artifacts in Designer: status and extension point

## Status: NOT IMPLEMENTED, nothing verified

The research report for this project found **no documented public API** to open or reveal an Integration Server
element in webMethods Designer / Service Designer. Specifically UNVERIFIED (no source found):

- Designer bundle symbolic names (`com.softwareag.*`, `com.wm.*` are guesses, not evidence)
- Ids of the Package Navigator view, the perspective and the editors
- Any command, handler, `IEditorInput`, adapter or service that navigates to a node by qualified name
- Whether Designer's Eclipse base accepts this plug-in (Designer 11.1 is probably Eclipse 4.25 / Java 17: PARTIAL evidence)

FuzzyFind therefore does **not** fake navigation. The default behaviour is `NoopOpener`: "Open in Designer" is disabled in
the context menu, and Enter / double-click on a result shows the inline message
"Opening in Designer is not available: copy the name instead." Users copy the qualified name (Ctrl+C) or the path
(Ctrl+Shift+C) and use Designer's own search.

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
5. Test against a real Designer. Until then the opener must stay out of the shipped feature.
