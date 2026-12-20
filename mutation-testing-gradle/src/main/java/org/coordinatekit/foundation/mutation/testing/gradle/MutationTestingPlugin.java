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

import org.gradle.api.GradleException;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Runs PITest on the classes a change touches. The plugin is applied to the root project and reacts
 * to {@code info.solidsoft.pitest} in every project that applies it, never applying PITest itself,
 * so the build keeps ownership of the PITest versions, its excluded tests, and its JVM arguments. A
 * project without PITest is never selected.
 *
 * <p>
 * In each such project the plugin gives {@code outputFormats}, {@code timestampedReports},
 * {@code targetTests}, and {@code threads} defaults that the build's own {@code pitest} block
 * overrides, and lets one {@code pitest} task run at a time. When one of the
 * {@code mutationTesting.changedSince}, {@code mutationTesting.classesFile}, and
 * {@code mutationTesting.targetClasses} properties is set, the plugin also owns each {@code pitest}
 * task's {@code targetClasses} and {@code failWhenNoMutations}, and skips a task whose module holds
 * no selected class. Without any of them a run behaves as PITest does.
 *
 * <p>
 * The root {@code mutationTestChanged} task depends on the {@code pitest} task of each module that
 * owns a selected class, and of no other module, so an unaffected module is not even compiled.
 * Under {@code mutationTesting.changedSince} it also depends on {@code writeChangedClasses}, which
 * records the selection in a file before any Java is compiled or mutated. The selection is made
 * once, while Gradle builds the task graph.
 *
 * @see ClassSelection
 * @see MutationTestingExtension
 */
public class MutationTestingPlugin implements Plugin<Project> {
    /**
     * The selection one build makes. It reads the projects, so it lives only while the build is
     * configured, and no task holds a reference to it.
     */
    private static final class BuildSelection {
        /** The {@code mutationTesting} block. */
        private final MutationTestingExtension extension;

        /** The projects that apply both PITest and {@code java}, filled in as they do. */
        private final List<Project> pitestProjects = new ArrayList<>();

        /** The root project. */
        private final Project root;

        /** The selected classes by module path, or {@code null} until they are first asked for. */
        private @Nullable Map<String, SortedSet<String>> selected;

        /**
         * Creates a selection that has not been made yet.
         *
         * @param root the root project
         * @param extension the {@code mutationTesting} block
         */
        BuildSelection(Project root, MutationTestingExtension extension) {
            this.root = root;
            this.extension = extension;
        }

        /**
         * Returns the files that differ from a ref, as a configuration input of the build.
         *
         * @param ref the ref
         * @return the files' absolute paths
         */
        private List<String> changedFiles(String ref) {
            return root.getProviders().of(ChangedFilesSource.class, spec -> {
                spec.getParameters().getRef().set(ref);
                spec.getParameters().getRootDirectory().set(root.getLayout().getProjectDirectory());
            }).get();
        }

        /**
         * Returns the selected classes, making the selection on the first call.
         *
         * @return the class names by the path of the module that owns them, leaving out a module that owns
         *         none, and empty when no property narrows the run
         */
        Map<String, SortedSet<String>> classes() {
            if (selected == null) {
                selected = select();
            }
            return selected;
        }

        /**
         * Returns every selected class, whichever module owns it.
         *
         * @return the class names, in order
         */
        SortedSet<String> classNames() {
            return classes().values().stream().flatMap(Set::stream).collect(Collectors.toCollection(TreeSet::new));
        }

        /**
         * Returns a source set's Java directories.
         *
         * @param sourceSet the source set
         * @return the absolute paths, with {@code /} as the separator
         */
        private static List<String> directories(SourceSet sourceSet) {
            return sourceSet.getJava().getSrcDirs().stream().map(BuildSelection::realPath).toList();
        }

        /**
         * Returns the lines of a classes file, as a configuration input of the build.
         *
         * @param path the file, resolved against the root project when relative
         * @return the class names
         * @throws InvalidUserDataException if the file does not exist
         */
        private List<String> listedClasses(String path) {
            Provider<String> text = root.getProviders()
                    .fileContents(root.getLayout().getProjectDirectory().file(path))
                    .getAsText();
            if (!text.isPresent()) {
                throw new InvalidUserDataException(
                        CLASSES_FILE + " names " + root.file(path) + ", which does not exist."
                );
            }
            return ClassSelection.lines(text.get());
        }

        /**
         * Returns a module as the mapping sees it, with its source directories resolved of links the same
         * way the changed files are.
         *
         * @param project a project that applies {@code java}
         * @return the module
         */
        private static ClassSelection.SourceModule module(Project project) {
            SourceSetContainer sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
            return new ClassSelection.SourceModule(
                    project.getPath(),
                    directories(sourceSets.getByName(SourceSet.MAIN_SOURCE_SET_NAME)),
                    directories(sourceSets.getByName(SourceSet.TEST_SOURCE_SET_NAME))
            );
        }

        /**
         * Returns a directory's absolute path, resolved of links when the directory exists.
         *
         * @param directory the directory
         * @return the path with {@code /} as the separator
         * @throws UncheckedIOException if the directory exists and cannot be resolved
         */
        private static String realPath(File directory) {
            Path path = directory.toPath().toAbsolutePath().normalize();
            try {
                Path real = Files.exists(path) ? path.toRealPath() : path;
                return real.toString().replace(File.separatorChar, '/');
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        /**
         * Makes the selection that the set property asks for.
         *
         * @return the class names by module path
         */
        private Map<String, SortedSet<String>> select() {
            String selector = selector();
            if (selector == null) {
                return Map.of();
            }
            // Configure-on-demand would otherwise leave a module out, and its changes unmutated.
            for (Project project : root.getSubprojects()) {
                root.evaluationDependsOn(project.getPath());
            }
            List<ClassSelection.SourceModule> modules = pitestProjects.stream().map(BuildSelection::module).toList();
            Predicate<String> isFile = path -> Files.isRegularFile(Path.of(path));
            String value = root.getProviders().gradleProperty(selector).get();
            return switch (selector) {
                case CHANGED_SINCE -> ClassSelection
                        .fromChangedFiles(changedFiles(value), modules, extension.getTestSuffixes().get(), isFile);
                case CLASSES_FILE -> ClassSelection.fromListedClasses(listedClasses(value), modules, isFile);
                default -> ClassSelection.fromTargetClasses(value, modules, isFile);
            };
        }

        /**
         * Returns the name of the property that narrows the run.
         *
         * @return the property name, or {@code null} when none is set
         * @throws InvalidUserDataException if more than one is set
         */
        @Nullable
        String selector() {
            List<String> set = setSelectors();
            if (set.size() > 1) {
                throw new InvalidUserDataException(
                        "Set only one of " + CHANGED_SINCE + ", " + CLASSES_FILE + ", and " + TARGET_CLASSES
                                + ". This build sets " + String.join(" and ", set) + "."
                );
            }
            return set.isEmpty() ? null : set.get(0);
        }

        /**
         * Returns the narrowing properties the build sets, without judging how many there are.
         *
         * @return the property names
         */
        List<String> setSelectors() {
            return Stream.of(CHANGED_SINCE, CLASSES_FILE, TARGET_CLASSES)
                    .filter(name -> root.getProviders().gradleProperty(name).isPresent())
                    .toList();
        }
    }

    /** The property that selects the classes changed since a Git ref. */
    static final String CHANGED_SINCE = "mutationTesting.changedSince";

    /** The property that selects the classes a file lists. */
    static final String CLASSES_FILE = "mutationTesting.classesFile";

    /** The name of the block a build configures the selection through. */
    private static final String EXTENSION_NAME = "mutationTesting";

    /** The name the shared service that serialises PITest is registered under. */
    private static final String LIMIT_NAME = "mutationTestingPitestLimit";

    /** The id of the PITest plugin this one reacts to but never applies. */
    private static final String PITEST_PLUGIN_ID = "info.solidsoft.pitest";

    /** The property that names the classes to mutate. */
    static final String TARGET_CLASSES = "mutationTesting.targetClasses";

    /** The name of the {@code mutationTestChanged} task. */
    private static final String TASK_NAME = "mutationTestChanged";

    /** The name of the task that writes the class list. */
    private static final String WRITE_TASK_NAME = "writeChangedClasses";

    /** Instantiated by Gradle when a build applies the plugin. */
    public MutationTestingPlugin() {}

    @Override
    public void apply(Project project) {
        if (project.getParent() != null) {
            throw new GradleException(
                    "org.coordinatekit.foundation.mutation-testing belongs on the root project, but it was applied to "
                            + project.getPath() + ". It reaches every project that applies " + PITEST_PLUGIN_ID
                            + " from there."
            );
        }
        MutationTestingExtension extension = project.getExtensions()
                .create(EXTENSION_NAME, MutationTestingExtension.class);
        extension.getTestSuffixes().convention(List.of("Test"));

        Provider<PitestLimit> limit = project.getGradle()
                .getSharedServices()
                .registerIfAbsent(LIMIT_NAME, PitestLimit.class, spec -> spec.getMaxParallelUsages().set(1));
        BuildSelection selection = new BuildSelection(project, extension);
        TaskProvider<WriteChangedClasses> write = project.getTasks()
                .register(WRITE_TASK_NAME, WriteChangedClasses.class, task -> {
                    task.setDescription("Writes the class list that " + CHANGED_SINCE + " selects.");
                    task.getClassList()
                            .set(project.getLayout().getBuildDirectory().file("mutation-testing/changed-classes.txt"));
                    task.getClassNames().set(project.provider(selection::classNames));
                    task.getSelectedBy().set(project.provider(selection::selector));
                });
        // The ordering is declared here and not in projectsEvaluated, because configure-on-demand builds
        // the task graph before that, which is too late for an ordering rule.
        boolean writesList = selection.setSelectors().contains(CHANGED_SINCE);
        project.allprojects(each -> {
            if (writesList) {
                each.getTasks().withType(JavaCompile.class).configureEach(task -> task.mustRunAfter(write));
            }
            each.getPlugins()
                    .withId(
                            PITEST_PLUGIN_ID,
                            pitest -> each.getPlugins().withType(JavaPlugin.class).configureEach(java -> {
                                PitestConfiguration.configure(each, limit);
                                if (writesList) {
                                    PitestConfiguration.runAfter(each, write);
                                }
                                selection.pitestProjects.add(each);
                            })
                    );
        });

        project.getTasks().register(TASK_NAME, MutationTestChanged.class, task -> {
            task.setGroup("verification");
            task.setDescription("Runs pitest in the modules that own a selected class.");
            task.dependsOn(
                    project.provider(
                            () -> selection.classes()
                                    .keySet()
                                    .stream()
                                    .map(path -> project.project(path).getTasks().named(PitestConfiguration.TASK_NAME))
                                    .toList()
                    )
            );
            task.dependsOn(
                    project.provider(() -> CHANGED_SINCE.equals(selection.selector()) ? List.of(write) : List.of())
            );
            task.getSelectedBy().set(project.provider(selection::selector));
        });

        // Narrowing waits for the projects to be evaluated, which also puts it after PITest's own task
        // configuration. Configure-on-demand builds the task graph before this, so a task may already be
        // realized and select right here, evaluating more projects. Hence the copy.
        project.getGradle().projectsEvaluated(gradle -> {
            if (selection.setSelectors().isEmpty()) {
                return;
            }
            for (Project each : List.copyOf(selection.pitestProjects)) {
                PitestConfiguration
                        .narrow(each, () -> selection.classes().getOrDefault(each.getPath(), new TreeSet<>()));
            }
        });
    }
}
