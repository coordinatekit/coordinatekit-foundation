# coordinatekit-foundation

The base layer CoordinateKit's projects build on. Functionality more than one repository needs is implemented here once and consumed as a published library.

It includes `architecture`, the ArchUnit rules CoordinateKit's Java modules follow; `cli-brand`, the brand banner CoordinateKit's command-line tools print; `changelog-gradle`, the Gradle plugin that generates `CHANGELOG.md` from conventional commits; `conventions`, the Eclipse formatter profile and license header CoordinateKit's Java sources are formatted against; Concordance, the member-order rule those sources follow, which takes three modules of its own; `aggregate-javadoc-gradle`, the Gradle plugin that aggregates a multi-module build's Javadoc; `mutation-testing-gradle`, the plugin that runs PITest on the classes a change touches; `third-party-licenses-gradle`, the plugin that checks a build's dependency licenses and renders its third-party attribution file; and `version-references-gradle`, the plugin that rewrites the version references in a build's documents and build files when it releases. Every jar comes straight from Maven Central; see [RELEASE.md](RELEASE.md) for how a release ships and how to depend on a `-SNAPSHOT` build instead.

## Architecture

`FoundationArchitecture` runs CoordinateKit's ArchUnit rules over one module's classes and fails with a single report listing every violation. All rules are on by default except `EXCEPTION_MARKERS` and `PACKAGE_CYCLES`, which are opt-in. They cover constant naming, deprecated and forbidden APIs, protected members of final classes, the `Impl` suffix and the `I` interface prefix, public fields, records in the public API, records named `*Configuration`, generic exceptions in `throws` clauses, the shape of exceptions (a JDK parent, `final`, and a `serialVersionUID`) and their markers, `System.out` and `System.err`, utility classes, logger naming, the visibility and disabling of tests, and picocli commands, options, and mixins. The picocli and SLF4J rules match their types by name, so a module needs neither library. The `Rule` enum lists every rule with what it checks. Add the module as a test dependency, which brings ArchUnit with it.

```groovy
dependencies {
    testImplementation "org.coordinatekit.foundation:architecture:0.6.0"
}
```

A module calls it from one test. The anchor class fixes the namespace: its package is the module's root package, and every class under it is examined.

```java
class ArchitectureTest {
    @Test
    void architecture__followsConventions() {
        FoundationArchitecture.builder(ArchitectureTest.class).build().check();
    }
}
```

The builder adjusts what the check examines. `exclude` removes classes from one rule, `excludeNamespace` removes them from every rule, `disable` turns a rule off for a stated reason, `enable` turns on a rule that is off by default, `commandVersionProvider` requires every picocli command to name one version provider class, `exceptionMarkers` names the marker interfaces that every exception implements one of and turns on `EXCEPTION_MARKERS`, and `exceptionMarkerBase` names the interface every marker extends. `addRule` and `addCheck` add a rule or check of the module's own beside the built-in ones.

```java
FoundationArchitecture.builder(ArchitectureTest.class)
        .exclude(Rule.SYSTEM_STREAMS, Main.class)
        .excludeNamespace("com.example.widgets.benchmark..")
        .disable(Rule.PUBLIC_API_RECORDS, "records are package-private by design here")
        .enable(Rule.PACKAGE_CYCLES)
        .commandVersionProvider("com.example.cli.ExampleVersionProvider")
        .exceptionMarkers("com.example.widgets.InputFailure", "com.example.widgets.StateFailure")
        .exceptionMarkerBase("com.example.widgets.WidgetFailure")
        .build()
        .check();
```

The check imports every class under the namespace from the classpath and refuses to run if they come from more than one root. Gradle puts a project dependency on the test classpath as a jar, which is left out, so a Gradle run sees only the module's own classes. IntelliJ puts class directories there instead, so a module whose package nests inside another's, such as `geocoding` and `geocoding.benchmark`, picks up the nested module's classes. The failure names each root and its packages, and `excludeNamespace` on the packages that belong to another module silences it.

## CLI brand

`Banner` renders the globe mark and wordmark, choosing a layout that fits the terminal's width and dropping color when output is piped or whenever the caller's ANSI decision says no, however the consumer computes it: `NO_COLOR`, a `--ansi` flag, or anything else. Add it as an ordinary dependency.

```groovy
dependencies {
    implementation "org.coordinatekit.foundation:cli-brand:0.6.0"
}
```

`render` returns the art as a string, so printing it is the whole integration; where it appears and the ANSI decision belong to the consumer:

```java
System.out.print(new Banner().render(ansiEnabled));
```

## Changelog

`changelog-gradle` publishes a Gradle plugin, applied under the id `org.coordinatekit.foundation.changelog`, that generates `CHANGELOG.md` from conventional commits. It applies [git-changelog](https://github.com/tomasbjerre/git-changelog-gradle-plugin) and configures its `gitChangelog` task with CoordinateKit's template, which lists Breaking Changes, Deprecated, Features, Bug Fixes, Performance, Build, and Reverts for each release, linking every entry to its pull request or, for a commit that landed without one, to the commit. A squash-merged commit's trailing `(#NN)` becomes the pull request link, and a `DEPRECATED:` footer files a commit under Deprecated.

git-changelog publishes to the Gradle Plugin Portal and this plugin to Maven Central, so `settings.gradle` has to name both among its plugin repositories:

```groovy
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
```

The links are built from `repoUrl` in `gradle.properties`.

```groovy
plugins {
    id "org.coordinatekit.foundation.changelog" version "0.6.0"
}
```

```properties
repoUrl=https://github.com/coordinatekit/crf
```

`./gradlew gitChangelog` then rewrites `CHANGELOG.md` from the whole history. A build that sets no `repoUrl` fails when the task runs. The task renders into its own temporary directory, and the plugin moves the result over `CHANGELOG.md` only once it exists, so a failed run fails the build and leaves the previous file untouched, even when git-changelog itself only logs the error and finishes green.

A repository whose earlier releases predate conventional commits starts the changelog after the last of them and carries those releases in a Markdown file that is appended after the generated ones. Both properties are optional:

```groovy
foundationChangelog {
    fromRevision = "v0.1.0"
    initialRelease = file(".infra/changelog_initial_release.md")
}
```

A release can write its changelog before its tag exists. With `releaseVersion` set, the commits above the last tag render as that release, under the heading, date, and link a tag on `HEAD` would give them. The value is three dot-separated numbers such as `0.4.0`, without the `v` the plugin adds, and anything else fails the build before the task runs. The release is dated from the newest commit it holds, so a changelog regenerated once the tag is pushed comes out the same only while the tagged commit has that date and adds no commit of its own that the template renders. A release pull request merged the next day, for example, dates the regenerated heading a day later. Unset, which is the default, those commits stay out of the file. A build released through gradle-release reads it from the property that plugin passes into its nested builds:

```groovy
foundationChangelog {
    releaseVersion = providers.gradleProperty("release.releaseVersion")
}
```

## Concordance

Concordance is the member-order rule CoordinateKit's Java sources follow. A type declares its enum constants, then its constants, then its fields, then its constructors, then its methods, and each category is sorted alphabetically and case-insensitively inside itself. Constructors are the one exception, running by ascending parameter count. Nested types can sit anywhere in a type, and their own members are checked like any other type's. An Error Prone check enforces the rule and a Gradle plugin configures the check, so a consuming build writes no `-Xep` flags of its own.

| Module                                                | What it holds                                                                                 |
| ----------------------------------------------------- | --------------------------------------------------------------------------------------------- |
| `org.coordinatekit.foundation:concordance`            | The two exemption annotations and `MemberCategory`. The only one a consumer compiles against. |
| `org.coordinatekit.foundation:concordance-errorprone` | The check. It belongs on Error Prone's own classpath, which the plugin arranges.              |
| `org.coordinatekit.foundation:concordance-gradle`     | The Gradle plugin, applied under the id `org.coordinatekit.foundation.concordance`.           |

The plugin publishes to Maven Central rather than to the Gradle Plugin Portal, so `settings.gradle` has to name Central among its plugin repositories:

```groovy
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
```

The build then applies it beside `net.ltgt.errorprone`. The plugin reacts to that one rather than applying it, so the Error Prone version, the `error_prone_core` coordinate, and the compiler arguments all stay yours; a build that forgets the line fails with a message naming it. The check jar is resolved at the plugin's own version, so the two are always the same release. The check is built against Error Prone 2.50.0; consuming a significantly older or newer release may cause binary incompatibilities.

```groovy
plugins {
    id "net.ltgt.errorprone" version "5.1.0"
    id "org.coordinatekit.foundation.concordance" version "0.6.0"
}

dependencies {
    errorprone "com.google.errorprone:error_prone_core:2.50.0"
    compileOnly "org.coordinatekit.foundation:concordance:0.6.0"
    testCompileOnly "org.coordinatekit.foundation:concordance:0.6.0"
}

concordance {
    scaffoldingFieldTypes = ["org.slf4j.Logger"]
    lifecycleAnnotations = [
        "org.junit.jupiter.api.BeforeAll", "org.junit.jupiter.api.BeforeEach",
        "org.junit.jupiter.api.AfterEach", "org.junit.jupiter.api.AfterAll",
    ]
}
```

Both lists are empty by default and matched by fully qualified name against resolved types, so nothing is exempt unless a build says so. A field of a scaffolding type, such as a logger, and a method carrying a lifecycle annotation are invisible to the check, and the members on either side of one compare with each other. `severity` is the third property and defaults to `ERROR`, because a build that applies the plugin has adopted the rule; the check's own declared severity is `WARNING`, so it never breaks a build it arrives in unasked.

Two annotations grant the exemptions a build cannot express as configuration, and both require a reason. `@IntentionalOrder(members = {...}, reason = "...")` on a type frees whole categories of its members, for a type whose declaration order carries meaning the alphabet would destroy, such as a width ladder running richest to leanest. `@IgnoreOrder(reason = "...")` on a single member takes it out of the check entirely.

## Aggregate Javadoc

A multi-module build publishes one set of Javadoc pages, not one per module. The `org.coordinatekit.foundation:aggregate-javadoc-gradle` module publishes a Gradle plugin, under the id `org.coordinatekit.foundation.aggregate-javadoc`, that registers the root project's `aggregateJavadoc` task, so a repository takes the wiring as a plugin instead of copying it into its own build script.

The plugin needs Gradle 8.11 or newer, and fails when it is applied under an older one.

The plugin publishes to Maven Central rather than to the Gradle Plugin Portal, so `settings.gradle` has to name Central among its plugin repositories. For `-SNAPSHOT` versions, see [RELEASE.md](RELEASE.md#consuming-snapshots):

```groovy
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
```

The root project applies the plugin and configures it in an `aggregateJavadoc` block:

```groovy
plugins {
    id "org.coordinatekit.foundation.aggregate-javadoc" version "0.6.0"
}

aggregateJavadoc {
    title = "Example"
    links = ["https://docs.oracle.com/en/java/javase/21/docs/api/"]
    wordForms = ["cli": "CLI"]
}
```

The block's `projects` property names the modules the task covers. It defaults to every subproject that applies `java`, so a build sets it only to narrow or widen that, as in `projects = subprojects.findAll { it.name != "docs" }`. The `title` property is the one required setting, and a build that leaves it out fails at the end of evaluation with a message naming it. `links` and `wordForms` are empty by default.

`aggregateJavadoc` writes to `build/docs/aggregateJavadoc` and fails on any Javadoc warning. Each module gets a tab of its own, so its package has to be the module's own group plus its name with the dashes turned into dots: `cli-brand` in group `org.example` lives in `org.example.cli.brand`. A tab is titled by the module name's segments, each capitalised, followed by `Module`, and `wordForms` overrides the segments that should not be capitalised, such as `cli` for `CLI`. The tabs are in alphabetical order of those titles without the `Module` suffix, ignoring case, so `Concordance Module` comes ahead of `Concordance Gradle Module`. Each module's package pattern ends in `*`, so the pattern for `concordance` also matches the packages of `concordance-gradle`. Javadoc gives a package to the longest pattern that matches it, whatever order the groups are registered in, so those packages still land on the `concordance-gradle` tab.

The task's classpath carries what the selected modules compile against through their dependency configurations: everything their `compileClasspath` extends, including `implementation`, `compileOnly`, and the configurations of a feature variant on the main source set, the BOMs those name through `platform(...)`, and the modules they depend on, which are built but not documented. Files a build adds straight to a source set's compile classpath, as in `sourceSets.main.compileClasspath += files(...)`, belong to no configuration and are not carried. The root project resolves it through its own `aggregateJavadocClasspath` configuration, so the root has to reach every repository those dependencies come from. Repositories declared in `allprojects { }` or in `dependencyResolutionManagement` cover it, and a build that declares them only in `subprojects { }` fails to resolve the classpath. Each selected module offers its dependencies to the root under the `aggregate-javadoc-classpath` capability, which nothing else asks for, so an ordinary dependency on a selected module still gets that module's classes.

The root resolves one graph across every selected module, so conflict resolution happens across modules: if `a` compiles against Guava 31 and `b` against 33, Javadoc sees only 33. Settings a module applies to its own resolution do not reach the classpath, because the root's configuration is the one resolved. That covers a `resolutionStrategy` or `exclude` on the module's `compileClasspath`, `java.consistentResolution`, dependency substitution, and dependency locking.

Anything else a build needs on the task goes through `tasks.named`, which defers the configuration until the task is realized:

```groovy
tasks.named("aggregateJavadoc", Javadoc) {
    options.addMultilineStringsOption("-add-exports").value = ["jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED"]
}
```

The settings that depend on the selection are read once every project has been evaluated, so realizing the task early, as `allprojects { tasks.withType(Javadoc) { } }` does, is safe. The title, the links, and the groups come only from the `aggregateJavadoc` block, and a `tasks.named` action that sets the title is overwritten. The Javadoc tool comes from the root project's toolchain, so a build that sets a toolchain only in `subprojects { }` will run the task with the daemon's JDK.

## Conventions

The jar holds two entries and no code:

```
org/coordinatekit/foundation/conventions/eclipse_java_coordinatekit.xml
org/coordinatekit/foundation/conventions/license_header.txt
```

It is not a Gradle plugin and it configures nothing on its own. A consumer loads whichever file it wants and wires it into its own build, so it keeps control of its formatting setup and can adopt one file without the other.

Declare a configuration to hold the jar, then read the formatter profile out of it:

```groovy
configurations {
    conventions
}

dependencies {
    conventions "org.coordinatekit.foundation:conventions:0.6.0"
}

def conventionsBase = "org/coordinatekit/foundation/conventions"

spotless {
    java {
        eclipse("4.21").configXml(resources.text.fromArchiveEntry(
                configurations.conventions.singleFile,
                "$conventionsBase/eclipse_java_coordinatekit.xml").asString())
        licenseHeaderFile file("config/license_header.txt")
        target "src/**/*.java"
        trimTrailingWhitespace()
        toggleOffOn()
    }
}
```

With Spotless 8.11.0, `help` and `compileJava` don't resolve the jar under this recipe, but `tasks` and `spotlessCheck` do.

The example points `licenseHeaderFile` at the consumer's own file rather than at `license_header.txt` from the jar. The bundled header names CoordinateKit's copyright holder and Apache-2.0, so it suits this repository's own projects and nothing else. Take it only if that is genuinely your header.

### Loading the files without Gradle

Nothing about the jar assumes Gradle or Spotless. Both entries are plain text and can be unpacked with any zip tool, checked into a repository, or fed to a different formatter:

```
unzip -j conventions-0.6.0.jar 'org/coordinatekit/foundation/conventions/*' -d config/
```

## Mutation testing

`org.coordinatekit.foundation:mutation-testing-gradle` is a Gradle plugin, applied under the id `org.coordinatekit.foundation.mutation-testing`, that runs [PITest](https://pitest.org) on the classes a change touches, across a multi-module build. A `mutationTestChanged` run narrowed to one changed class compiles that class's module and the modules it depends on, and mutates only that class.

The plugin publishes to Maven Central and the [PITest Gradle plugin](https://github.com/szpak/gradle-pitest-plugin) to the Gradle Plugin Portal, so `settings.gradle` has to name both among its plugin repositories. For `-SNAPSHOT` versions, see [RELEASE.md](RELEASE.md#consuming-snapshots):

```groovy
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
```

The plugin goes on the root project, and only there. It reacts to `info.solidsoft.pitest` in every project that applies it and never applies PITest itself, so a project without PITest is never selected. The root `plugins` block still has to name PITest with `apply false`, because that puts PITest's classes where this plugin can see them. The plugin is built against version 1.19.0 of the PITest plugin.

```groovy
plugins {
    id "info.solidsoft.pitest" version "1.19.0" apply false
    id "org.coordinatekit.foundation.mutation-testing" version "0.6.0"
}

subprojects {
    apply plugin: "java-library"
    apply plugin: "info.solidsoft.pitest"

    group = "com.example.widgets"

    repositories {
        mavenCentral()
    }

    pitest {
        junit5PluginVersion = "1.2.3"
        pitestVersion = "1.30.2"
    }
}
```

### Settings

The PITest Gradle plugin provides the `pitest` block and task, and this plugin changes a few things around them. A narrowed run is one that sets a property from [Narrowing a run](#narrowing-a-run).

| Setting or behavior                                                 | Without this plugin                        | With this plugin                                                          | Decided by         |
| ------------------------------------------------------------------- | ------------------------------------------ | ------------------------------------------------------------------------- | ------------------ |
| `targetTests`                                                       | A copy of `targetClasses`                  | `<group>.*`, or the block's `targetClasses` when the project has no group | The `pitest` block |
| `threads`                                                           | 1                                          | Every core when `CI` is set, otherwise half of them                       | The `pitest` block |
| `outputFormats`                                                     | HTML                                       | HTML and XML                                                              | The `pitest` block |
| `timestampedReports`                                                | Off                                        | Off                                                                       | The `pitest` block |
| `targetClasses`, in a narrowed run                                  | The block's value, or `<group>.*`          | The selected classes and their nested classes                             | This plugin        |
| `failWhenNoMutations`, in a narrowed run                            | The block's value, or `true`               | `false`                                                                   | This plugin        |
| Directories a narrowed selection reads                              | `mainSourceSets` and `testSourceSets`      | The same source sets, in any project                                      | The `pitest` block |
| `pitest` in a module with no selected class                         | Runs                                       | Skipped                                                                   | This plugin        |
| `pitest` tasks running at once                                      | As many as Gradle runs in parallel         | One across the build                                                      | This plugin        |
| Versions, exclusions, mutators, timeouts, thresholds, JVM arguments | The block's value, or PITest's own default | Unchanged                                                                 | The `pitest` block |

The "`pitest` block" rows are defaults or untouched settings, so a value the build sets wins. The "This plugin" rows apply whatever the block says, and no setting turns off the one-task limit.

The `targetTests` default matters in a narrowed run. A copy of the narrowed `targetClasses` would match `Foo` but not `FooTest`, and every mutant would show `NO_COVERAGE`. The `threads` default makes up for the one-task limit: each `pitest` task has the cores to itself while compilation stays parallel. The XML report is for tools that read results, and setting `timestampedReports` pins the report path whatever PITest's default is.

Narrowing has three consequences for a build's own settings:

- A `targetClasses` restriction in the `pitest` block does not apply to a narrowed run. To keep classes out of every run, use `excludedClasses`.
- Narrowing limits which classes are mutated, not which tests are considered.
- A threshold such as `mutationThreshold` is measured over only the selected classes in each module.

### Narrowing a run

A run is narrowed by setting one of three properties. Each applies to `pitest` and to the root `mutationTestChanged` task, and setting more than one fails the build. A module with no selected class skips its `pitest` task, but `./gradlew pitest` still compiles it. Only `mutationTestChanged` leaves it out of the build, unless another module depends on it.

| Property                        | Selects                                                                   |
| ------------------------------- | ------------------------------------------------------------------------- |
| `mutationTesting.changedSince`  | The classes changed between a Git ref and the working tree                |
| `mutationTesting.classesFile`   | The classes listed one per line in a file, at a path relative to the root |
| `mutationTesting.targetClasses` | The classes or patterns named, separated by commas                        |

```
./gradlew mutationTestChanged -PmutationTesting.changedSince=main
```

The `mutationTestChanged` task depends on the `pitest` task of each module that owns a selected class, and it fails when none of the three properties is set. Running `./gradlew pitest` without them mutates everything, as PITest does on its own.

With `mutationTesting.changedSince`, the comparison starts at the merge base of `HEAD` and the ref, so `main` does not count work that landed on `main` after the branch left it, and `HEAD^1` compares with the first parent itself. Committed, uncommitted, and untracked files count. Git submodules are ignored, so a change inside one is not seen, and a module whose sources live in a submodule is never selected. A shallow clone needs a fetch depth that reaches the merge base, such as 2 for `HEAD^1` on a pull request's merge commit.

A changed main class is selected, along with its nested classes. Deleted files, `package-info.java`, and `module-info.java` select nothing. A changed test selects the class it is named for: `FooTest` selects `Foo` when `Foo` is a main class in the same module and package. A build with other conventions lists their suffixes:

```groovy
mutationTesting {
    testSuffixes = ["Test", "IT"]
}
```

A module's main and test directories are those of the source sets its `pitest` block names in `mainSourceSets` and `testSourceSets`, which default to `main` and `test`. An `integrationTest` source set added to `testSourceSets` is covered by `testSuffixes = ["Test", "IT"]`.

A name in `mutationTesting.classesFile` that matches no class is ignored, which lets a list made on one commit run on an older one. A pattern, meaning a line containing `*` or `?`, goes to every module, as it does in `mutationTesting.targetClasses`. In `mutationTesting.targetClasses`, a name that matches no class also goes to every module.

### Class list

Under `mutationTesting.changedSince`, `mutationTestChanged` writes the selected class names to `build/mutation-testing/changed-classes.txt` in the root project, sorted and one per line. A separate task, `writeChangedClasses`, writes the list before any Java is compiled or mutated, so it holds the current selection even when a `pitest` task then fails. When nothing is selected, the task deletes the file instead. The other two properties leave it alone. The file can be passed back as `mutationTesting.classesFile` to run the same classes elsewhere.

## Third-party licenses

`org.coordinatekit.foundation:third-party-licenses-gradle` is a Gradle plugin, applied under the id `org.coordinatekit.foundation.third-party-licenses`, that checks the licenses of a build's runtime dependencies and renders the `THIRD-PARTY-LICENSES.txt` its distribution ships. It applies and configures the [dependency-license-report](https://github.com/jk1/Gradle-License-Report) plugin itself, so a consuming build never touches that plugin's own block. The plugin holds logic only. The license texts, the allowlist, the normalizer bundle, the license overrides, and the copyright notices are the consumer's compliance decisions and stay in the consumer's repository. The license report's own tasks declare themselves incompatible with the configuration cache, so Gradle runs any build that includes them, `check` among them, without it.

The plugin itself publishes to Maven Central, but the license report plugin it applies publishes only to the Gradle Plugin Portal, so `settings.gradle` needs both repositories in its plugin resolution:

```groovy
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
```

The build applies the plugin beside `application` and describes its licenses in a `thirdPartyLicenses` block:

```groovy
plugins {
    id "application"
    id "org.coordinatekit.foundation.third-party-licenses" version "0.6.0"
}

thirdPartyLicenses {
    excludeGroups = ["org.example"]
    excludeBoms = true
    licenseOverrides = ["org.example.legacy:legacy-core": "MIT License"]
    copyrightNotices = ["org.example.legacy:legacy-core": "Copyright (c) 2009 Example Authors"]
    licenses {
        register("Apache License, Version 2.0") {
            text = file("licenses/Apache-2.0.txt")
            includeNoticeFile = true
        }
        register("MIT License") {
            text = file("licenses/MIT.txt")
            noticeRequired = true
        }
        register("Eclipse Public License - v 2.0") {
            text = file("licenses/EPL-2.0.txt")
            reciprocalLabel = "the Eclipse Public License"
        }
    }
}
```

Modules are keyed `group:artifact`. Each license is registered by the normalized name the license report gives it, and only `text` is required. `noticeRequired` fails the build for a dependency under that license with no entry in `copyrightNotices`, which MIT and the BSD licenses need because keeping the copyright notice is their obligation. `includeNoticeFile` copies a dependency's own notice file out of its jar—searched for in any of `META-INF/NOTICE`, `NOTICE`, `META-INF/NOTICE.txt`, `NOTICE.txt`, `META-INF/NOTICE.md`, or `NOTICE.md` (case-insensitive)—which Apache 2.0 asks for. `reciprocalLabel` marks a license as reciprocal or copyleft and names its family in the source-availability sentence of the preamble, which lists exactly the families present among the dependencies. `excludeBoms` is `false` by default.

Two files sit beside the build script by default, and both locations can be changed through `allowedLicensesFile` and `normalizerBundleFile`:

- `allowed-licenses.json` lists the license each runtime dependency may carry, in the format of the license report's `checkLicense` task. An entry with an empty `moduleLicense` allows a dependency whose POM declares none, and a `licenseOverrides` entry supplies the license name for the attribution (but the allowlist check still validates the POM's declared license, so the override does not avoid the need for an allowlist entry for what the POM actually declares). When a dependency declares several licenses, the attribution names the first one the allowlist approves for that module, preferring a registered one. The allowlist cannot choose between two licenses it approves, so `licenseOverrides` is the way to pick one. Every non-empty `moduleLicense` has to be satisfied by a registered license, and the project fails at evaluation if one is not. As in the license report, a `moduleLicense` is a regular expression that must match a whole registered name, and `.*` matches anything, so `Apache.*` is satisfied by a registered `Apache License, Version 2.0`. The file is read as leniently as the report reads it, so comments, unquoted keys, and single-quoted strings are fine.
- `license-normalizer-bundle.json` maps the spellings POMs use onto the names the rest of the configuration uses. It is merged with the license report's built-in bundle. When the file is absent, no normalizer runs.

`checkLicense` runs as part of `check` and fails on a dependency whose license is not allowed. `generateThirdPartyLicenses` renders the attribution into `build/reports/third-party-licenses` and, under the `application` plugin, adds it to the main distribution. It fails on a dependency whose license is not registered and on a required copyright notice that is missing, and both messages name the block that fixes them. Both tasks read `runtimeClasspath`, so the `java` plugin has to be applied.

The preamble of the rendered file says each dependency ships as a separate jar under `lib/`, and the source-availability sentence relies on that. It suits a distribution that lays its jars out under `lib/`, as `application` does, and does not suit a fat jar.

## Version references

`org.coordinatekit.foundation:version-references-gradle` is a Gradle plugin, applied under the id `org.coordinatekit.foundation.version-references`, that rewrites the version references in a build's documents and build files at release time. It takes the version being released and the snapshot that follows it, and moves every tracked file that names the project to the right one of the two. The build's own version declaration is left to the release tooling, such as gradle-release. The plugin replaces the version-bumping script each CoordinateKit repository used to copy, so a new document format becomes a pull request here rather than a local edit in each. Every anchor comes from the Gradle model: the root project's group, the names of its subprojects, and the root project's own name. A repository configures only the paths to leave alone.

The plugin publishes to Maven Central and needs nothing from the Gradle Plugin Portal, so `settings.gradle` needs only `mavenCentral()` among its plugin repositories. For `-SNAPSHOT` versions, see [RELEASE.md](RELEASE.md#consuming-snapshots):

```groovy
pluginManagement {
    repositories {
        mavenCentral()
    }
}
```

The plugin goes on the root project, and only there. Applying it to a subproject fails the build.

```groovy
plugins {
    id "org.coordinatekit.foundation.version-references" version "0.6.0"
}

group = "com.example.widgets"
```

The group can be set after the `plugins` block, in `allprojects` or from a property, because the plugin reads it when the task runs.

```
./gradlew rewriteVersionReferences --release=<version> --next=<version>-SNAPSHOT
```

The task lists the files Git tracks under the root project, skips the binary ones, and rewrites each place a file names the project's version. `--release` must not end in `-SNAPSHOT` and `--next` must. When either option is absent, the task reads the `release.releaseVersion` and `release.newVersion` project properties, which gradle-release passes into its nested builds, so a build that uses it needs no options.

A build released through gradle-release runs the rewrite ahead of the build tasks that check and publish it, so the commit gradle-release makes carries the rewritten documents along with the version file:

```groovy
tasks.named("beforeReleaseBuild") {
    dependsOn tasks.named("rewriteVersionReferences")
}
```

A build that tracks a file as data, such as a test fixture or an archived document, leaves it out with `exclude`:

```groovy
foundationVersionReferences {
    exclude "docs/archive/**", "src/test/resources/**"
}
```

Globs are relative to the root project and use `/`. `*` matches within one path segment, `?` matches one character, and `**` matches across segments. A leading `**/` also matches at the root, and a glob ending in `/` excludes everything under that directory. An exclude that matches no tracked file logs a warning.

### What it rewrites

Each rule is anchored to the group, the module names, or the root project's name, so a dependency a document happens to name is left alone. With the group `com.example.widgets`, a module `alpha-core`, and a root project `widgets`, the forms are:

| Form                 | Example                                                                    | Moves to                                                   |
| -------------------- | -------------------------------------------------------------------------- | ---------------------------------------------------------- |
| Coordinate           | `com.example.widgets:alpha-core:1.1.0`                                     | the release, or the next version if it shows a `-SNAPSHOT` |
| Maven dependency     | a `<dependency>` block with that group and a module as its `artifactId`    | the release, or the next version if it shows a `-SNAPSHOT` |
| Jar filename         | `alpha-core-1.1.0.jar`, `alpha-core-1.1.0-sources.jar`                     | the release                                                |
| Plugin id            | `id "com.example.widgets.gizmo" version "1.1.0"`, in Groovy or Kotlin form | the release                                                |
| Archive name         | `widgets-1.1.0.tar.gz`, or a `widgets-1.1.0/` directory inside one         | the release                                                |
| Printed version line | `widgets 1.1.0 (build 7)`                                                  | the release                                                |

A coordinate or dependency is judged mention by mention, so a release coordinate and a snapshot coordinate on one line each go their own way. The other forms only ever advertise a release, so they move to the release version whatever version they show, including a `-SNAPSHOT`. A document that shows release coordinates keeps advertising the version that was just released, and one that shows snapshot coordinates tracks the version in development.

A version held in a property, such as `${widgets.version}`, is never rewritten, and neither is the build's own `version=` declaration or a POM's project `<version>`. Running the task a second time changes nothing and succeeds, so a release step that is retried after a failure is safe.

### The check

Before it writes anything, the task looks for a mention of the project that no rule recognised. A line is reported when it contains a coordinate of the project's group, a plugin id of that group (in a `plugins` block or in a version catalog, as a table or as an `"<id>:<version>"` string), a module jar filename, or a root archive name, and shows a version that is neither the release nor the next version, and no rule matched it. A line that a rule did recognise is reported too when a second mention on it keeps a version the rules left alone, as in `com.example.widgets:beta:1.2.3 and com.example.widgets:alpha-core:1.0.0.Final`. The build fails listing each `file:line`, and no file is written:

```
These lines name the project with a version that no rule recognises. Nothing was written.
  docs/setup.md:14
Add a rule to coordinatekit-foundation, or leave the file out with foundationVersionReferences { exclude "<path>" }.
```

The check cannot see a version held in a map notation, a Gradle declaration split across lines, or a property, so those need the file reviewed by hand.
