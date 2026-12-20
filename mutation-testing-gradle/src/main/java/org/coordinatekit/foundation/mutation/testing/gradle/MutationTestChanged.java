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

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeSet;

/**
 * The {@code mutationTestChanged} task. Its dependencies are the {@code pitest} tasks of the
 * modules that own a selected class, so by the time it runs they have finished. Its own work is the
 * class list: under {@code mutationTesting.changedSince} it writes the selected names, sorted and
 * one per line, or deletes the file when nothing is selected. The other two properties leave the
 * file alone.
 */
@UntrackedTask(because = "It records the selection, and a list left by an earlier run must not survive it")
public abstract class MutationTestChanged extends DefaultTask {
    /** Instantiated by Gradle, which generates the implementation of every property below. */
    public MutationTestChanged() {}

    /**
     * Where the class list goes.
     *
     * @return the file
     */
    @Internal
    public abstract RegularFileProperty getClassList();

    /**
     * The selected classes of every module.
     *
     * @return the class names
     */
    @Input
    public abstract SetProperty<String> getClassNames();

    /**
     * The property that selected the classes. It is optional so that a missing one fails with this
     * task's own message and not Gradle's.
     *
     * @return the property name
     */
    @Input
    @Optional
    public abstract Property<String> getSelectedBy();

    /**
     * Writes or deletes the class list.
     *
     * @throws InvalidUserDataException if no property narrowed the run
     * @throws GradleException if the list cannot be written or deleted
     */
    @TaskAction
    public void record() {
        if (!getSelectedBy().isPresent()) {
            throw new InvalidUserDataException(
                    "mutationTestChanged needs one of " + MutationTestingPlugin.CHANGED_SINCE + ", "
                            + MutationTestingPlugin.CLASSES_FILE + ", or " + MutationTestingPlugin.TARGET_CLASSES
                            + ". Set one with -P, or run pitest to mutate every class."
            );
        }
        if (!getSelectedBy().get().equals(MutationTestingPlugin.CHANGED_SINCE)) {
            return;
        }
        Path list = getClassList().get().getAsFile().toPath();
        try {
            if (getClassNames().get().isEmpty()) {
                Files.deleteIfExists(list);
                return;
            }
            StringBuilder text = new StringBuilder();
            new TreeSet<>(getClassNames().get()).forEach(name -> text.append(name).append('\n'));
            Files.createDirectories(list.getParent());
            Files.writeString(list, text);
        } catch (IOException e) {
            throw new GradleException("Could not write the class list " + list + ".", e);
        }
    }
}
