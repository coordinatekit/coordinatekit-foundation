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
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeSet;

/**
 * Writes the class list, the names {@code mutationTesting.changedSince} selects. They are sorted
 * and one per line, and the file is deleted when nothing is selected. Under the other two
 * properties the task leaves the file alone.
 *
 * <p>
 * The {@code pitest} and Java compilation tasks run after this one, so when one of them fails the
 * file still holds this build's selection and not an earlier one.
 */
@UntrackedTask(because = "It records the selection, and a list left by an earlier run must not survive it")
public abstract class WriteChangedClasses extends DefaultTask {
    /** Instantiated by Gradle, which generates the implementation of every property below. */
    public WriteChangedClasses() {}

    /**
     * Where the class list goes.
     *
     * @return the file
     */
    @OutputFile
    public abstract RegularFileProperty getClassList();

    /**
     * The selected classes of every module.
     *
     * @return the class names
     */
    @Input
    public abstract SetProperty<String> getClassNames();

    /**
     * The property that selected the classes, absent when none narrowed the run.
     *
     * @return the property name
     */
    @Input
    @Optional
    public abstract Property<String> getSelectedBy();

    /**
     * Writes or deletes the class list.
     *
     * @throws GradleException if the list cannot be written or deleted
     */
    @TaskAction
    public void record() {
        if (!MutationTestingPlugin.CHANGED_SINCE.equals(getSelectedBy().getOrNull())) {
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
