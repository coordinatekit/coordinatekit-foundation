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

import info.solidsoft.gradle.pitest.PitestPluginExtension;
import info.solidsoft.gradle.pitest.PitestTask;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.provider.Provider;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.TaskProvider;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.SortedSet;
import java.util.function.Supplier;

/**
 * Everything that names a type from the {@code info.solidsoft.pitest} plugin. Those types are a
 * {@code compileOnly} dependency, because the consumer owns PITest rather than this plugin, which
 * means they are absent from the build script classpath of a build that does not declare that
 * plugin.
 *
 * <p>
 * Keeping them out of {@link MutationTestingPlugin} is what lets that class still load there.
 * Gradle decorates a plugin class by generating a subclass, which resolves every method descriptor
 * it declares. Nothing here is touched until {@code info.solidsoft.pitest} has been applied.
 */
final class PitestConfiguration {
    /**
     * Skips a narrowed task whose module holds no selected class. It reads the task's own property, so
     * the configuration cache stores it without a reference to any project.
     */
    private static final class HasSelectedClasses implements Spec<Task> {
        @Override
        public boolean isSatisfiedBy(Task task) {
            return !((PitestTask) task).getTargetClasses().get().isEmpty();
        }
    }

    /** The name PITest gives its task. */
    static final String TASK_NAME = "pitest";

    /** Not instantiated; everything here is static. */
    private PitestConfiguration() {}

    /**
     * Sets the defaults a build's {@code pitest} block can override, and makes every PITest task wait
     * its turn. The defaults are conventions, so a value the build sets wins whenever it sets it.
     *
     * @param project a project that applies both PITest and {@code java}
     * @param limit the service that lets one PITest task run at a time
     */
    static void configure(Project project, Provider<PitestLimit> limit) {
        PitestPluginExtension pitest = project.getExtensions().getByType(PitestPluginExtension.class);
        pitest.getOutputFormats().convention(List.of("HTML", "XML"));
        pitest.getTargetTests().convention(project.provider(() -> targetTests(project, pitest)));
        int processors = Runtime.getRuntime().availableProcessors();
        pitest.getThreads()
                .convention(
                        project.getProviders()
                                .environmentVariable("CI")
                                .map(ci -> threads(true, processors))
                                .orElse(threads(false, processors))
                );
        pitest.getTimestampedReports().convention(false);
        project.getTasks().withType(PitestTask.class).configureEach(task -> task.usesService(limit));
    }

    /**
     * Restricts a project's {@code pitest} task to the selected classes, whatever its {@code pitest}
     * block says. The classes are asked for only when the task is realized.
     *
     * @param project a project that {@link #configure} has been called on
     * @param selected the classes of this project's module that are selected
     */
    static void narrow(Project project, Supplier<SortedSet<String>> selected) {
        project.getTasks().named(TASK_NAME, PitestTask.class).configure(task -> {
            task.getTargetClasses().set(ClassSelection.withNestedClasses(selected.get()));
            task.getFailWhenNoMutations().set(false);
            task.onlyIf("a selected class is in this module", new HasSelectedClasses());
        });
    }

    /**
     * Orders a project's PITest tasks after a task, without adding that task to the build.
     *
     * @param project a project that {@link #configure} has been called on
     * @param first the task that goes first
     */
    static void runAfter(Project project, TaskProvider<?> first) {
        project.getTasks().withType(PitestTask.class).configureEach(task -> task.mustRunAfter(first));
    }

    /**
     * Returns the default tests to run, which are the ones in the project's group. Without a group
     * there is nothing to build a pattern from, so the classes the build's block targets stand in, as
     * they do when PITest is left to itself.
     *
     * @param project the project
     * @param pitest the project's {@code pitest} block
     * @return the test patterns, or {@code null} to leave the choice to PITest
     */
    private static @Nullable Set<String> targetTests(Project project, PitestPluginExtension pitest) {
        String group = project.getGroup().toString();
        return group.isEmpty() ? pitest.getTargetClasses().getOrNull() : Set.of(group + ".*");
    }

    /**
     * Returns the default number of mutation threads: every processor on CI, where the build owns the
     * machine, and half of them otherwise, so a local build leaves room for other work. Never fewer
     * than one.
     *
     * @param ci whether the build runs on CI
     * @param processors the number of available processors
     * @return the number of threads
     */
    static int threads(boolean ci, int processors) {
        return ci ? processors : Math.max(1, processors / 2);
    }
}
