# Building

Requirements: **JDK 17.0.x** (17 is the maximum), **Apache Maven 3.9.x** (3.9.11 used) and **Tycho 4.0.13** (pinned in the
root pom). Maven 3.10+ is not supported (Tycho 4.x does not work with maven-resolver 2.x) and Tycho 5 is not supported
(it needs JDK 21). The build downloads the Eclipse 2022-09 and Orbit 2022-09 p2 repositories from download.eclipse.org.

    # run from the repository root (the directory with pom.xml); check `java -version` = 17 and `mvn -version` = 3.9.x
    mvn -B clean verify
    tools/check-bytecode.sh        # all class files must be major version <= 61 (Java 17)

If JDK 17 is not the default, set `JAVA_HOME` for the command, for example (macOS, Homebrew)
`JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home mvn -B clean verify`.

Results: the p2 repository `FuzzyFindRepository/target/repository` (category "FuzzyFind") and its zip
`FuzzyFindRepository/target/org.brlog.fuzzyfind.repository-0.1.0-SNAPSHOT.zip`.
Install: Help > Install New Software > Add > Local... > `FuzzyFindRepository/target/repository`, untick "Group items by
category", tick FuzzyFind, restart, then Window > Show View > Other > FuzzyFind. See README.md for details, uninstall and
the verification status.

## Modules

| Module | Packaging | Purpose |
|---|---|---|
| `FuzzyFindTarget` | eclipse-target-definition | Target platform: Eclipse 2022-09 (4.25) + Orbit 2022-09 JUnit 5 |
| `FuzzyFind` | eclipse-plugin | Bundle `org.brlog.fuzzyfind` |
| `FuzzyFind.tests` | eclipse-test-plugin | Fragment `org.brlog.fuzzyfind.tests` (JUnit 5, no UI harness) |
| `FuzzyFindFeature` | eclipse-feature | `org.brlog.fuzzyfind.feature` |
| `FuzzyFindRepository` | eclipse-repository | p2 repo, `category.xml` |

## Java 17 rule

JDK 17 is the maximum: `java.release` = 17 in the root pom, bundles declare `JavaSE-17`, Tycho is pinned to 4.0.13
(`tycho.version`), no dependency or build plugin may need Java 18+. `JavaCompatibilityTest` asserts class file major <= 61 on
the shipped classes and `tools/check-bytecode.sh` scans every class file and jar under `target/`; it also reports (without
failing) source constructs that need Java 18+. The compiler on JDK 17 is the authority.

## Tests

`FuzzyFind.tests` runs under tycho-surefire (`useUIHarness=false`, `useUIThread=false`) during `mvn -B verify`: 187 tests at
the time of writing. Test classes must be named `*Test`. There is no UI test harness; the connector and scan tests use an
in-process mock Integration Server with invented `ASSUMED_*` fixtures (`FuzzyFind.tests/src/.../tests/fixtures`).

## Eclipse base

Compiled against Eclipse 2022-09 (4.25), the first release requiring Java 17, with JUnit 5.8.2 from the matching Orbit drop.
`Require-Bundle` entries carry no minimum versions. The plugin has not been run in a live workbench by this build, and
whether webMethods Designer 11.1 accepts it is unverified.

## Working in the Eclipse IDE (PDE)

No `.project`/`.classpath` files are committed. Create them with File > Import > Existing Maven Projects (m2e + Tycho
configurator), or set the target platform from `FuzzyFindTarget/FuzzyFind.target` first.
