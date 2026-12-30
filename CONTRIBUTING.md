# Contributing to CoordinateKit Foundation

## Mutation Testing

[PITest](https://pitest.org) makes small changes to a module's compiled code, called mutants, and runs the module's tests against each one. It covers every module except `conventions`, which has no code. It runs only when requested, not as part of `check` or `build`, and by default it analyzes the whole module.

```bash
./gradlew pitest              # every module
./gradlew :cli-brand:pitest   # one module
```

Each module writes its own HTML report to `<module>/build/reports/pitest/index.html`, and there is no combined report.

Gradle skips a module's run when none of its inputs have changed. The task then reports `UP-TO-DATE` or `FROM-CACHE` and prints no terminal summary. To run the analysis anyway, add `--rerun` to either command.

To narrow a local run, pass fully qualified class names, separated by commas. Each name includes its nested classes.

```bash
./gradlew :cli-brand:pitest -PmutationTesting.targetClasses=org.coordinatekit.foundation.cli.brand.Banner
```

On a pull request, CI mutates a class only when its main source changed, or when the test named `{Class}Test.java` in the same module and package changed. CI applies the rule by running `mutationTestChanged` with `mutationTesting.changedSince=HEAD^1`, and the plugin's `testSuffixes` setting changes which test names count (see "Narrowing a run" in the README). A change to a shared fixture, a helper, or any other test does not select the classes it exercises. To see results for those, run PITest locally.

To mutate the classes a branch changed, as CI does, run `./gradlew mutationTestChanged -PmutationTesting.changedSince=main`.

CI posts the results as a pull request comment, with an overall table and one row per source file. It compares them with a PITest run over the same classes on the base, the commit the pull request merges onto. The Test workflow does this through the [`run-mutation-tests`](https://github.com/coordinatekit/actions/tree/main/run-mutation-tests#readme) action, which runs the pull request's classes first and then the same classes on the base. The base run gets the pull request's class list through `mutationTesting.classesFile`, so a class the base lacks is skipped there and shows as `new`. Each ratio then shows the base's value, the pull request's value, and the change between them, and a file the base lacks shows as `new`. The base's reports are saved to the Actions cache under the base commit and the class list, so a later run with the same pair reuses them instead of running PITest on the base again.

When the base run writes no reports, for example because the base does not compile, the comment shows the pull request's results without a comparison. A base run that fails partway keeps the reports of the modules it finished, so the comment compares those, and every file in a module it did not finish shows as `new`. The workflow log shows what failed. Only a successful base run is cached, so the next run tries again. Each run is limited to 20 minutes. A base run that fails or times out logs a warning and does not fail the job. A failure in the pull request's own run does fail the job, before the base runs.

A push to the pull request that leaves nothing to report updates an existing comment to say so, and posts no new one. A pull request from a fork gets a read-only token, so CI cannot comment on it. Its results appear only in the job summary on the workflow run page. The score is informational and fails no check. The [`mutation-report` README](https://github.com/coordinatekit/mutation-report#readme) defines each column.

A push to `main` runs no PITest. To mutation-test every class in CI, run the Test workflow by hand. It writes the results to the job summary, without a comparison.

A `SURVIVED` mutant means a test ran the line but no assertion caught the change. A `NO_COVERAGE` mutant means that no test PITest ran reached the line. To judge how well the assertions catch changes, read "Test strength" in the terminal summary, which is the share of mutants detected among those that tests ran.

PITest skips the tests tagged `testkit`. Such a test runs a real Gradle build in a separate daemon, which loads the plugin from a jar on disk rather than from the mutated classes, so it cannot catch a mutant. In a plugin module, code that only a TestKit test reaches therefore shows `NO_COVERAGE`, even though `./gradlew test` runs it. This is often the work of a task action, such as rendering `THIRD-PARTY-LICENSES.txt`. It can also be wiring that takes effect only in a real build, such as the flags `concordance-gradle` adds to a compilation.

PITest also leaves out each module's `ArchitectureTest`, which checks how the code is structured rather than how it behaves. A mutant that no other test reaches therefore shows `NO_COVERAGE`. The `FoundationArchitectureTest` suite tests what the `architecture` module does, so it still runs.
