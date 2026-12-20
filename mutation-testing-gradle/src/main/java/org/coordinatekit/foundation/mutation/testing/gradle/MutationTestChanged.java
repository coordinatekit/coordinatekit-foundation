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
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

/**
 * The {@code mutationTestChanged} task. It depends on the {@code pitest} tasks of the modules that
 * own a selected class, and under {@code mutationTesting.changedSince} on
 * {@link WriteChangedClasses} too. Its own work is to fail a run that no property narrowed.
 */
@DisableCachingByDefault(because = "It only checks that a property is set")
public abstract class MutationTestChanged extends DefaultTask {
    /** Instantiated by Gradle, which generates the implementation of every property below. */
    public MutationTestChanged() {}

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
     * Fails a run that no property narrowed.
     *
     * @throws InvalidUserDataException if no property narrowed the run
     */
    @TaskAction
    public void requireSelection() {
        if (!getSelectedBy().isPresent()) {
            throw new InvalidUserDataException(
                    "mutationTestChanged needs one of " + MutationTestingPlugin.CHANGED_SINCE + ", "
                            + MutationTestingPlugin.CLASSES_FILE + ", or " + MutationTestingPlugin.TARGET_CLASSES
                            + ". Set one with -P, or run pitest to mutate every class."
            );
        }
    }
}
