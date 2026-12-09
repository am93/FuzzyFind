# FuzzyFind security notes

Result of a read-only security review of bundle `org.brlog.fuzzyfind` 0.5.0 and the hardening that followed. No critical or
high findings were reported.

## What is verified

- **The only outbound destination is the configured server.** The production bundle has exactly one network sink,
  `HttpInvokeConnector.invoke` (`HttpClient.sendAsync`). Its URL is `scheme://host:port` of the user's server profile plus a
  fixed, allowlisted service path; only query values (package, interface, node name) come from server data and they are
  URL-encoded. There is no browser, link, telemetry, update check, discovery, DNS lookup, hard-coded host, process launch,
  reflection, Java deserialization, XML or zip parsing. Build-time downloads (Eclipse and Orbit p2 repositories, Maven Central)
  are not part of the shipped plug-in.
- **Read-only allowlist.** `ReadOnlyServiceAllowlist.requireAllowed` is the first statement of `invoke`; only `GET` is used.
  The allowlist is a compile-time constant of seven services (`wm.server.packages:packageList`, `wm.server.ns:getNodeList`,
  `wm.server.packages:packageInfo`, `wm.server.ns:getNode`, `wm.server.triggers:getTriggerReport`,
  `pub.scheduler:getUserTaskList`, `wm.art.admin.connection:listAllResources`). They are read-style by name; the vendor does not
  document them as side-effect free.
- **Redirects are refused** (`HttpClient.Redirect.NEVER`). Any 3xx is a protocol error, the `Location` header is never read and
  the Authorization header is never re-sent elsewhere.
- **TLS** uses the JVM defaults (trust store, host name verification). There is no TrustManager, HostnameVerifier or SSLContext
  override and no "ignore certificate errors" option; servers with an internal CA need that CA in the JVM trust store.
- **Credential storage.** The password lives only in Equinox secure storage (node `/org.brlog.fuzzyfind/<profileId>`, no
  plain-text fallback). Preferences hold non-secret fields only (name, protocol, host, port, user name, timeouts, exclusions).
  The Authorization header is built per request; the password `char[]` and intermediate byte arrays are zeroed.
- **Responses are bounded:** 8 MiB per response, limits on depth, folders and artifacts per scan.

## Hardening applied after the review

| Review item | Change |
|---|---|
| F1 trace / report / index leaks | The scan trace keeps shorter samples (600 characters, at most 6 shape samples and 15 suspect samples), strips control characters, and masks addresses and e-mails in addition to the credential patterns. `CredentialScrubber` now also masks `passwd`, `passphrase`, `secret`, `token`, `apikey`, `credential`, user/login style keys (`user`, `userName`, `dbUser`), JDBC URLs and any `scheme://user[:pass]@` userinfo. Adapter connection and trigger attributes stored in the index skip values of sensitive-looking keys (password, user, url, host, server, ...) and scrub the rest. The trace starts with a "review before sharing" note and the view repeats it when the trace is copied. |
| F3 host / URL validation | `ProfileValidator.hostError` accepts only ASCII DNS names, IPv4 literals and bracketed IPv6 literals (no scheme, port, userinfo, `%`, `@`, whitespace, control characters; non-ASCII names must be entered in punycode). Profiles loaded by `ProfileCodec` are validated too; invalid ones are skipped and counted (`Decoded.skipped`). `HttpInvokeConnector` turns any failure to build the request URI into a normal failed connection (`NETWORK`, "Invalid server address"). |
| F4 server names on the clipboard | `SafeText.sanitizeName` strips control, format (bidi, zero width) and separator characters and caps the length at 512; it is applied to copied names/paths, to the copy-on-open, and to the value passed to the configured command. Report and trace lines are stripped of control characters as well. |
| F8 index permissions | Index directories are created `rwx------` and files `rw-------` where the file system supports POSIX attributes (best effort, never a failure elsewhere). |
| F10 regex stalls | Exclusion regexes keep their per-name step/time budget; in addition every `PackageExclusions` instance (one scan or view load) has a cumulative 5 s budget, after which regex rules stop matching and a warning is reported. |

## Accepted residual risks (informational)

- **F2 default proxy selector.** The JDK `HttpClient` is built without `.proxy(...)`, so it uses `ProxySelector.getDefault()`,
  which may be installed by the Eclipse network bundle. For `http://` profiles a proxy therefore sees the Basic credentials;
  for `https://` it sees only host and port (CONNECT). Behaviour is unchanged on purpose. Prefer https profiles. No
  `Authenticator` is set, so no proxy credentials are sent.
- **F5 extension point.** Any installed bundle can contribute an `artifactOpener` and runs in-process (normal Eclipse trust
  model). The configured command receives the (sanitized) qualified name as a parameter; configure only commands that treat
  it as plain text.
- **F9 Designer integration report** lists workspace project names and a shallow file layout; review it before sending.
- **F11 supply chain.** GitHub Actions are pinned by tag, not by commit SHA, and the p2 repository and its bundles are not
  signed, so users cannot verify the provenance of the build. Not changed here.
- **Secure storage** quality depends on the platform keyring; password `String`s created by SWT text fields cannot be wiped.
- The clipboard is an out-of-process channel: anything copied (names, reports, traces) is visible to clipboard managers.
- A local user with write access to the workspace preferences or the plug-in state directory can already alter profiles and the
  index; this is outside the plug-in's trust boundary.
