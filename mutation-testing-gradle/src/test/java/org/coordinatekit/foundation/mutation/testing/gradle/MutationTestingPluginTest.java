/*
 * Copyright 2025-present Andy Marek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.coordinatekit.foundation.mutation.testing.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import info.solidsoft.gradle.pitest.PitestPluginExtension;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Unit and functional tests for {@link MutationTestingPlugin}. The defaults, and a build overriding
 * them, are read straight off PITest's extension through {@link ProjectBuilder}. Which tasks enter
 * the graph, what the configuration cache makes of a selection, and what PITest then does need a
 * real build, so they run through TestKit against a fixture with the modules {@code alpha} and
 * {@code beta}, each holding one class and its test.
 *
 * <p>
 * The fixture puts the plugin on its own {@code buildscript} classpath beside PITest's, because
 * {@code GradleRunner.withPluginClasspath()} would load it where it cannot see PITest's types. The
 * versions the fixture pins arrive as system properties the test task sets, and
 * {@code testKit.fixtureJvmArgs}, when set, goes into its {@code gradle.properties} so that the
 * fixture builds' coverage is recorded. Each method that starts a TestKit build is tagged
 * {@code testkit}, and PITest skips it because the daemon never runs the mutant.
 */
class MutationTestingPluginTest {
    /** The class list's path below the fixture. */
    private static final String CLASS_LIST = "build/mutation-testing/changed-classes.txt";

    /** The id the plugin is applied under. */
    private static final String PLUGIN_ID = "org.coordinatekit.foundation.mutation-testing";

    @Test
    void apply__aBuildOverridesTheDefaults() {
        // ARRANGE //
        Project root = ProjectBuilder.builder().build();
        Project before = module(root, "before");
        Project after = module(root, "after");
        PitestPluginExtension setBefore = pitest(before);
        setBefore.getThreads().set(7);
        setBefore.getTargetTests().set(Set.of("before.*"));

        // ACT //
        root.getPluginManager().apply(PLUGIN_ID);
        PitestPluginExtension setAfter = pitest(after);
        setAfter.getThreads().set(9);
        setAfter.getOutputFormats().set(Set.of("CSV"));
        setAfter.getTimestampedReports().set(true);

        // ASSERT //
        assertEquals(7, setBefore.getThreads().get());
        assertEquals(Set.of("before.*"), setBefore.getTargetTests().get());
        assertEquals(9, setAfter.getThreads().get());
        assertEquals(Set.of("CSV"), setAfter.getOutputFormats().get());
        assertTrue(setAfter.getTimestampedReports().get());
    }

    @Test
    void apply__defaults() {
        // ARRANGE //
        Project root = ProjectBuilder.builder().build();
        Project module = module(root, "module");
        module.setGroup("com.example");
        root.getPluginManager().apply(PLUGIN_ID);

        // ACT //
        PitestPluginExtension pitest = pitest(module);

        // ASSERT //
        assertEquals(Set.of("HTML", "XML"), pitest.getOutputFormats().get());
        assertFalse(pitest.getTimestampedReports().get());
        assertEquals(Set.of("com.example.*"), pitest.getTargetTests().get());
        assertTrue(pitest.getThreads().get() >= 1);
        assertEquals(
                List.of("Test"),
                root.getExtensions().getByType(MutationTestingExtension.class).getTestSuffixes().get()
        );
        assertEquals(
                1,
                root.getGradle()
                        .getSharedServices()
                        .getRegistrations()
                        .getByName("mutationTestingPitestLimit")
                        .getMaxParallelUsages()
                        .get()
        );
    }

    @Test
    void apply__failsOnASubproject() {
        // ARRANGE //
        Project root = ProjectBuilder.builder().build();
        Project child = ProjectBuilder.builder().withParent(root).withName("child").build();

        // ACT //
        GradleException thrown = assertThrows(GradleException.class, () -> child.getPluginManager().apply(PLUGIN_ID));

        // ASSERT //
        // Gradle wraps whatever a plugin throws from apply.
        String cause = thrown.getCause().getMessage();
        assertTrue(cause.contains("root project"), cause);
        assertTrue(cause.contains(":child"), cause);
    }

    @Test
    void apply__readsAGroupSetLate() {
        // ARRANGE //
        Project root = ProjectBuilder.builder().build();
        Project module = module(root, "module");
        root.getPluginManager().apply(PLUGIN_ID);
        PitestPluginExtension pitest = pitest(module);

        // ACT //
        root.getAllprojects().forEach(project -> project.setGroup("com.example.late"));

        // ASSERT //
        assertEquals(Set.of("com.example.late.*"), pitest.getTargetTests().get());
    }

    @Test
    void apply__withoutAGroupLeavesTheTestsToTheTargetClasses() {
        // ARRANGE //
        Project project = ProjectBuilder.builder().build();
        project.getPluginManager().apply(PLUGIN_ID);
        PitestPluginExtension pitest = pitest(project);

        // ACT //
        pitest.getTargetClasses().set(Set.of("com.example.*"));

        // ASSERT //
        assertEquals(Set.of("com.example.*"), pitest.getTargetTests().get());
    }

    /**
     * Asserts that a build's output holds every fragment.
     *
     * @param output the output
     * @param fragments the text it should hold
     */
    private static void assertContainsAll(String output, String... fragments) {
        for (String fragment : fragments) {
            assertTrue(output.contains(fragment), "expected '" + fragment + "' in:\n" + output);
        }
    }

    /**
     * Makes the directory a repository and commits everything in it.
     *
     * @param directory the fixture
     * @throws GitAPIException if a Git operation fails
     */
    private static void commit(Path directory) throws GitAPIException {
        try (Git git = Git.init().setDirectory(directory.toFile()).setInitialBranch("main").call()) {
            git.add().addFilepattern(".").call();
            git.commit()
                    .setMessage("base")
                    .setAuthor("Test", "test@example.com")
                    .setCommitter("Test", "test@example.com")
                    .setSign(false)
                    .call();
        }
    }

    /**
     * Creates a subproject that applies {@code java}.
     *
     * @param root the parent project
     * @param name the subproject's name
     * @return the subproject
     */
    private static Project module(Project root, String name) {
        Project module = ProjectBuilder.builder().withParent(root).withName(name).build();
        module.getPluginManager().apply("java");
        return module;
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__acceptsAClassesFileNamingAnUnknownClass(@TempDir Path directory) throws IOException {
        // ARRANGE //
        writeFixture(directory, "");
        write(directory, "classes.txt", "fixture.gone.Gone\n\n");
        write(directory, CLASS_LIST, "left alone\n");

        // ACT //
        BuildResult result = runner(directory, "mutationTestChanged", "-PmutationTesting.classesFile=classes.txt")
                .build();

        // ASSERT //
        assertEquals(TaskOutcome.SUCCESS, Objects.requireNonNull(result.task(":mutationTestChanged")).getOutcome());
        assertEquals(1, result.getTasks().size(), result.getOutput());
        assertEquals("left alone\n", Files.readString(directory.resolve(CLASS_LIST)));
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__deletesAStaleClassListWhenNothingIsSelected(@TempDir Path directory)
            throws GitAPIException, IOException {
        // ARRANGE //
        writeFixture(directory, "");
        commit(directory);
        write(directory, CLASS_LIST, "fixture.alpha.Alpha\n");

        // ACT //
        runner(directory, "mutationTestChanged", "-PmutationTesting.changedSince=HEAD").build();

        // ASSERT //
        assertFalse(Files.exists(directory.resolve(CLASS_LIST)));
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__entersOnlyTheAffectedModules(@TempDir Path directory)
            throws GitAPIException, IOException {
        // ARRANGE //
        writeFixture(directory, "");
        commit(directory);
        touch(directory, "alpha/src/test/java/fixture/alpha/AlphaTest.java");

        // ACT //
        BuildResult result = runner(
                directory,
                "mutationTestChanged",
                "-PmutationTesting.changedSince=HEAD",
                "--dry-run"
        ).build();

        // ASSERT //
        String output = result.getOutput();
        assertTrue(output.contains(":alpha:compileJava"), output);
        assertTrue(output.contains(":alpha:pitest"), output);
        assertTrue(output.contains("targets [fixture.alpha.Alpha, fixture.alpha.Alpha$*] fails false"), output);
        assertFalse(output.contains(":beta:"), output);
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__failsWithoutAProperty(@TempDir Path directory) throws IOException {
        // ARRANGE //
        writeFixture(directory, "");

        // ACT //
        BuildResult result = runner(directory, "mutationTestChanged").buildAndFail();

        // ASSERT //
        assertContainsAll(
                result.getOutput(),
                "mutationTestChanged needs one of",
                "mutationTesting.changedSince",
                "mutationTesting.classesFile",
                "mutationTesting.targetClasses"
        );
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__failsWithoutTheClassesFile(@TempDir Path directory) throws IOException {
        // ARRANGE //
        writeFixture(directory, "");

        // ACT //
        BuildResult result = runner(directory, "mutationTestChanged", "-PmutationTesting.classesFile=absent.txt")
                .buildAndFail();

        // ASSERT //
        assertContainsAll(result.getOutput(), "mutationTesting.classesFile names", "absent.txt, which does not exist.");
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__failsWithSeveralProperties(@TempDir Path directory) throws IOException {
        // ARRANGE //
        writeFixture(directory, "");

        // ACT //
        BuildResult changed = runner(
                directory,
                "mutationTestChanged",
                "-PmutationTesting.changedSince=HEAD",
                "-PmutationTesting.targetClasses=fixture.alpha.Alpha"
        ).buildAndFail();
        BuildResult full = runner(
                directory,
                "pitest",
                "-PmutationTesting.classesFile=classes.txt",
                "-PmutationTesting.targetClasses=fixture.alpha.Alpha"
        ).buildAndFail();

        // ASSERT //
        assertContainsAll(
                changed.getOutput(),
                "This build sets mutationTesting.changedSince and mutationTesting.targetClasses."
        );
        assertContainsAll(
                full.getOutput(),
                "This build sets mutationTesting.classesFile and mutationTesting.targetClasses."
        );
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__ownsAClassOfAnExtraMainSourceSet(@TempDir Path directory) throws IOException {
        // ARRANGE //
        writeFixture(directory, """
                project(":alpha") {
                    sourceSets {
                        extra
                    }
                    pitest {
                        mainSourceSets = [sourceSets.main, sourceSets.extra]
                    }
                }
                """);
        write(directory, "alpha/src/extra/java/fixture/alpha/Extra.java", "package fixture.alpha; class Extra {}\n");

        // ACT //
        BuildResult result = runner(
                directory,
                "mutationTestChanged",
                "-PmutationTesting.targetClasses=fixture.alpha.Extra",
                "--dry-run"
        ).build();

        // ASSERT //
        assertContainsAll(result.getOutput(), ":alpha:pitest", "targets [fixture.alpha.Extra, fixture.alpha.Extra$*]");
        assertFalse(result.getOutput().contains(":beta:"), result.getOutput());
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__ownsTheTargetClassesOverTheBuildsBlock(@TempDir Path directory) throws IOException {
        // ARRANGE //
        writeFixture(directory, """
                subprojects {
                    pitest {
                        targetClasses = ["other.*"]
                        failWhenNoMutations = true
                    }
                }
                """);
        write(directory, "classes.txt", "fixture.beta.Beta\nfixture.gone.Gone\n");

        // ACT //
        BuildResult narrowed = runner(
                directory,
                "mutationTestChanged",
                "-PmutationTesting.classesFile=classes.txt",
                "--dry-run"
        ).build();
        BuildResult full = runner(directory, "pitest", "--dry-run").build();

        // ASSERT //
        assertContainsAll(narrowed.getOutput(), "targets [fixture.beta.Beta, fixture.beta.Beta$*] fails false");
        assertFalse(narrowed.getOutput().contains(":alpha:"), narrowed.getOutput());
        assertContainsAll(full.getOutput(), "targets [other.*] fails true");
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__reusesTheConfigurationCacheUntilAnotherClassChanges(@TempDir Path directory)
            throws GitAPIException, IOException {
        // ARRANGE //
        writeFixture(directory, "");
        commit(directory);
        touch(directory, "alpha/src/main/java/fixture/alpha/Alpha.java");
        GradleRunner runner = runner(
                directory,
                "mutationTestChanged",
                "-PmutationTesting.changedSince=HEAD",
                "--configuration-cache",
                "--dry-run"
        );
        runner.build();

        // ACT //
        BuildResult identical = runner.build();
        touch(directory, "beta/src/main/java/fixture/beta/Beta.java");
        BuildResult changed = runner.build();

        // ASSERT //
        assertContainsAll(identical.getOutput(), "Reusing configuration cache", ":alpha:pitest");
        assertFalse(identical.getOutput().contains(":beta:"), identical.getOutput());
        assertFalse(changed.getOutput().contains("Reusing configuration cache"), changed.getOutput());
        assertContainsAll(changed.getOutput(), ":alpha:pitest", ":beta:pitest");
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__seesAListedClassAddedAfterTheConfigurationCacheEntry(@TempDir Path directory)
            throws IOException {
        // ARRANGE //
        writeFixture(directory, "");
        write(directory, "classes.txt", "fixture.beta.Later\n");
        GradleRunner runner = runner(
                directory,
                "mutationTestChanged",
                "-PmutationTesting.classesFile=classes.txt",
                "--configuration-cache",
                "--dry-run"
        );
        BuildResult absent = runner.build();

        // ACT //
        write(directory, "beta/src/main/java/fixture/beta/Later.java", "package fixture.beta; class Later {}\n");
        BuildResult added = runner.build();

        // ASSERT //
        assertFalse(absent.getOutput().contains(":beta:pitest"), absent.getOutput());
        assertContainsAll(added.getOutput(), ":beta:pitest");
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__selectsEveryModuleUnderConfigureOnDemand(@TempDir Path directory)
            throws GitAPIException, IOException {
        // ARRANGE //
        writeFixture(directory, "");
        // A module that applies PITest in its own script, which configure-on-demand does not run for a
        // root task until something asks for it.
        write(directory, "settings.gradle", """
                rootProject.name = "fixture"
                include "alpha", "beta", "gamma"
                """);
        write(directory, "gamma/build.gradle", """
                apply plugin: "java"
                apply plugin: "info.solidsoft.pitest"
                """);
        write(directory, "gamma/src/main/java/fixture/gamma/Gamma.java", "package fixture.gamma; class Gamma {}\n");
        commit(directory);
        touch(directory, "gamma/src/main/java/fixture/gamma/Gamma.java");

        // ACT //
        BuildResult changed = runner(
                directory,
                ":mutationTestChanged",
                "-PmutationTesting.changedSince=HEAD",
                "--configure-on-demand",
                "--dry-run"
        ).build();
        BuildResult oneModule = runner(
                directory,
                ":alpha:pitest",
                "-PmutationTesting.changedSince=HEAD",
                "--configure-on-demand",
                "--dry-run"
        ).build();

        // ASSERT //
        assertContainsAll(
                changed.getOutput(),
                ":gamma:pitest",
                "targets [fixture.gamma.Gamma, fixture.gamma.Gamma$*] fails false"
        );
        assertContainsAll(oneModule.getOutput(), "targets [] fails false");
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__selectsFromTheConfiguredSourceSets(@TempDir Path directory)
            throws GitAPIException, IOException {
        // ARRANGE //
        writeFixture(directory, """
                mutationTesting {
                    testSuffixes = ["Test", "IT"]
                }
                project(":alpha") {
                    sourceSets {
                        integrationTest
                    }
                    pitest {
                        testSourceSets = [sourceSets.test, sourceSets.integrationTest]
                    }
                }
                """);
        commit(directory);
        write(
                directory,
                "alpha/src/integrationTest/java/fixture/alpha/AlphaIT.java",
                "package fixture.alpha; class AlphaIT {}\n"
        );

        // ACT //
        BuildResult result = runner(
                directory,
                "mutationTestChanged",
                "-PmutationTesting.changedSince=HEAD",
                "--dry-run"
        ).build();

        // ASSERT //
        assertContainsAll(result.getOutput(), ":alpha:pitest", "targets [fixture.alpha.Alpha, fixture.alpha.Alpha$*]");
        assertFalse(result.getOutput().contains(":beta:"), result.getOutput());
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__sendsAPatternToEveryModule(@TempDir Path directory) throws IOException {
        // ARRANGE //
        writeFixture(directory, "");
        write(directory, CLASS_LIST, "left alone\n");

        // ACT //
        BuildResult result = runner(
                directory,
                "mutationTestChanged",
                "-PmutationTesting.targetClasses=fixture.*",
                "--dry-run"
        ).build();

        // ASSERT //
        assertContainsAll(
                result.getOutput(),
                ":alpha:pitest",
                ":beta:pitest",
                "targets [fixture.*, fixture.*$*] fails false"
        );
        assertEquals("left alone\n", Files.readString(directory.resolve(CLASS_LIST)));
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__usesACustomTestSuffix(@TempDir Path directory) throws GitAPIException, IOException {
        // ARRANGE //
        writeFixture(directory, """
                mutationTesting {
                    testSuffixes = ["Test", "IT"]
                }
                """);
        commit(directory);
        write(directory, "beta/src/test/java/fixture/beta/BetaIT.java", "package fixture.beta; class BetaIT {}\n");

        // ACT //
        BuildResult result = runner(
                directory,
                "mutationTestChanged",
                "-PmutationTesting.changedSince=HEAD",
                "--dry-run"
        ).build();

        // ASSERT //
        assertContainsAll(result.getOutput(), "targets [fixture.beta.Beta, fixture.beta.Beta$*] fails false");
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__writesTheClassListWhenCompilationFails(@TempDir Path directory)
            throws GitAPIException, IOException {
        // ARRANGE //
        writeFixture(directory, "");
        commit(directory);
        write(directory, CLASS_LIST, "fixture.beta.Beta\n");
        Path source = directory.resolve("alpha/src/main/java/fixture/alpha/Alpha.java");
        Files.writeString(source, Files.readString(source) + "not Java\n");

        // ACT //
        // Named first, so that without the ordering rule it would run before the list is written.
        BuildResult result = runner(
                directory,
                ":alpha:compileJava",
                "mutationTestChanged",
                "-PmutationTesting.changedSince=HEAD"
        ).buildAndFail();

        // ASSERT //
        assertEquals(TaskOutcome.FAILED, Objects.requireNonNull(result.task(":alpha:compileJava")).getOutcome());
        assertNull(result.task(":mutationTestChanged"));
        assertEquals("fixture.alpha.Alpha\n", Files.readString(directory.resolve(CLASS_LIST)));
    }

    @Tag("testkit")
    @Test
    void mutationTestChanged__writesTheClassListWhenPitestFails(@TempDir Path directory)
            throws GitAPIException, IOException {
        // ARRANGE //
        writeFixture(directory, "");
        commit(directory);
        write(directory, CLASS_LIST, "fixture.beta.Beta\n");
        Path test = directory.resolve("alpha/src/test/java/fixture/alpha/AlphaTest.java");
        Files.writeString(test, Files.readString(test).replace("assertEquals(3,", "assertEquals(4,"));

        // ACT //
        // Named first, so that without the ordering rule it would run before the list is written.
        BuildResult result = runner(
                directory,
                ":alpha:pitest",
                "mutationTestChanged",
                "-PmutationTesting.changedSince=HEAD"
        ).buildAndFail();

        // ASSERT //
        assertEquals(TaskOutcome.FAILED, Objects.requireNonNull(result.task(":alpha:pitest")).getOutcome());
        assertNull(result.task(":mutationTestChanged"));
        assertEquals("fixture.alpha.Alpha\n", Files.readString(directory.resolve(CLASS_LIST)));
    }

    /**
     * Applies PITest to a project, and {@code java} if it is not already applied.
     *
     * @param project the project
     * @return the project's {@code pitest} block
     */
    private static PitestPluginExtension pitest(Project project) {
        project.getPluginManager().apply("java");
        project.getPluginManager().apply("info.solidsoft.pitest");
        return project.getExtensions().getByType(PitestPluginExtension.class);
    }

    @Tag("testkit")
    @Test
    void pitest__buildsOutsideARepositoryWithoutChangedSince(@TempDir Path directory) throws IOException {
        // ARRANGE //
        writeFixture(directory, "");

        // ACT //
        BuildResult plain = runner(directory, "compileJava", "--configuration-cache").build();
        BuildResult full = runner(directory, "pitest", "--configuration-cache", "--dry-run").build();
        BuildResult targeted = runner(
                directory,
                "pitest",
                "-PmutationTesting.targetClasses=fixture.alpha.Alpha",
                "--configuration-cache",
                "--dry-run"
        ).build();

        // ASSERT //
        assertEquals(TaskOutcome.SUCCESS, Objects.requireNonNull(plain.task(":alpha:compileJava")).getOutcome());
        assertContainsAll(full.getOutput(), ":alpha:pitest", ":beta:pitest");
        assertContainsAll(targeted.getOutput(), "targets [fixture.alpha.Alpha, fixture.alpha.Alpha$*] fails false");
    }

    @Tag("testkit")
    @Test
    void pitest__mutatesOnlyTheChangedModule(@TempDir Path directory) throws GitAPIException, IOException {
        // ARRANGE //
        writeFixture(directory, "");
        commit(directory);
        touch(directory, "alpha/src/main/java/fixture/alpha/Alpha.java");
        GradleRunner runner = runner(
                directory,
                "pitest",
                "mutationTestChanged",
                "-PmutationTesting.changedSince=HEAD",
                "--configuration-cache"
        );

        // ACT //
        BuildResult first = runner.build();
        Files.delete(directory.resolve(CLASS_LIST));
        BuildResult second = runner.build();

        // ASSERT //
        assertEquals(TaskOutcome.SUCCESS, Objects.requireNonNull(first.task(":alpha:pitest")).getOutcome());
        assertEquals(TaskOutcome.SKIPPED, Objects.requireNonNull(first.task(":beta:pitest")).getOutcome());
        assertTrue(Files.exists(directory.resolve("alpha/build/reports/pitest/mutations.xml")));
        assertFalse(Files.exists(directory.resolve("beta/build/reports/pitest/mutations.xml")));
        assertContainsAll(second.getOutput(), "Reusing configuration cache");
        assertEquals(TaskOutcome.SKIPPED, Objects.requireNonNull(second.task(":beta:pitest")).getOutcome());
        assertEquals("fixture.alpha.Alpha\n", Files.readString(directory.resolve(CLASS_LIST)));
    }

    /**
     * Returns the plugin under test as a Groovy list literal of file paths, read from the metadata file
     * {@code java-gradle-plugin} generates onto the test classpath.
     *
     * @return a Groovy list literal naming every entry of the plugin's runtime classpath
     * @throws IOException if the metadata file cannot be read
     */
    private static String pluginClasspath() throws IOException {
        Properties metadata = new Properties();
        try (InputStream entries = MutationTestingPluginTest.class.getClassLoader()
                .getResourceAsStream("plugin-under-test-metadata.properties")) {
            metadata.load(Objects.requireNonNull(entries, "plugin-under-test-metadata.properties is missing"));
        }
        return Arrays.stream(metadata.getProperty("implementation-classpath").split(File.pathSeparator))
                .map(entry -> "\"" + entry + "\"")
                .collect(Collectors.joining(", ", "[", "]"));
    }

    /**
     * Returns a runner for a fixture build.
     *
     * @param directory the fixture
     * @param arguments the build's arguments
     * @return a runner rooted there
     */
    private static GradleRunner runner(Path directory, String... arguments) {
        List<String> all = new ArrayList<>(Arrays.asList(arguments));
        all.add("--stacktrace");
        return GradleRunner.create().withProjectDir(directory.toFile()).withArguments(all);
    }

    /**
     * Changes a file's content without changing what it compiles to.
     *
     * @param directory the fixture
     * @param path the file
     * @throws IOException if the file cannot be written
     */
    private static void touch(Path directory, String path) throws IOException {
        Path file = directory.resolve(path);
        Files.writeString(file, Files.readString(file) + "// changed\n");
    }

    /**
     * Writes a file, creating the directories above it.
     *
     * @param directory the fixture
     * @param path the file's path
     * @param content the content
     * @throws IOException if the file cannot be written
     */
    private static void write(Path directory, String path, String content) throws IOException {
        Path file = directory.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    /**
     * Writes a consumer build of two modules that applies the plugin and PITest, followed by the given
     * text. While the task graph is ready, the build prints what each {@code pitest} task in it
     * targets, which a dry run shows without running PITest.
     *
     * @param directory the project directory to write into
     * @param block Gradle script appended to the root build script
     * @throws IOException if the fixture cannot be written
     */
    private static void writeFixture(Path directory, String block) throws IOException {
        write(directory, "settings.gradle", """
                rootProject.name = "fixture"
                include "alpha", "beta"
                """);
        String jvmArgs = System.getProperty("testKit.fixtureJvmArgs");
        if (jvmArgs != null) {
            Properties properties = new Properties();
            properties.setProperty("org.gradle.jvmargs", jvmArgs);
            try (OutputStream file = Files.newOutputStream(directory.resolve("gradle.properties"))) {
                properties.store(file, null);
            }
        }
        write(
                directory,
                "build.gradle",
                """
                        buildscript {
                            repositories {
                                gradlePluginPortal()
                            }
                            dependencies {
                                classpath "info.solidsoft.gradle.pitest:gradle-pitest-plugin:%s"
                                classpath files(%s)
                            }
                        }

                        apply plugin: "org.coordinatekit.foundation.mutation-testing"

                        configure([project(":alpha"), project(":beta")]) {
                            apply plugin: "java"
                            apply plugin: "info.solidsoft.pitest"

                            group = "fixture"

                            repositories {
                                mavenCentral()
                            }

                            dependencies {
                                testImplementation "org.junit.jupiter:junit-jupiter:%s"
                            }

                            test {
                                useJUnitPlatform()
                            }

                            pitest {
                                junit5PluginVersion = "%s"
                                pitestVersion = "%s"
                            }
                        }

                        gradle.taskGraph.whenReady { graph ->
                            graph.allTasks.findAll { it.name == "pitest" }.each {
                                def targets = it.targetClasses.get().sort()
                                println "${it.path} targets $targets fails ${it.failWhenNoMutations.getOrNull()}"
                            }
                        }
                        """.formatted(
                        System.getProperty("mutationTesting.pitestPluginVersion"),
                        pluginClasspath(),
                        System.getProperty("mutationTesting.junitVersion"),
                        System.getProperty("mutationTesting.pitestJunit5PluginVersion"),
                        System.getProperty("mutationTesting.pitestVersion")
                ) + block
        );
        for (String name : List.of("alpha", "beta")) {
            String type = name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
            write(directory, name + "/src/main/java/fixture/" + name + "/" + type + ".java", """
                    package fixture.%s;

                    public class %s {
                        public int add(int left, int right) {
                            return left + right;
                        }
                    }
                    """.formatted(name, type));
            write(directory, name + "/src/test/java/fixture/" + name + "/" + type + "Test.java", """
                    package fixture.%s;

                    import static org.junit.jupiter.api.Assertions.assertEquals;

                    import org.junit.jupiter.api.Test;

                    class %sTest {
                        @Test
                        void add() {
                            assertEquals(3, new %s().add(1, 2));
                        }
                    }
                    """.formatted(name, type, type));
        }
    }
}
