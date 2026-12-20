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

import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link ChangedFiles} as a value the configuration cache can watch. Gradle reads it again before
 * it reuses an entry and discards the entry when the list of changed files differs.
 */
abstract class ChangedFilesSource implements ValueSource<List<String>, ChangedFilesSource.Parameters> {
    /** What the reader needs. */
    interface Parameters extends ValueSourceParameters {
        /**
         * The ref the working tree is compared with.
         *
         * @return the ref
         */
        Property<String> getRef();

        /**
         * The directory the repository is searched for from.
         *
         * @return the root project directory
         */
        DirectoryProperty getRootDirectory();
    }

    /** Instantiated by Gradle. */
    public ChangedFilesSource() {}

    @Override
    public List<String> obtain() {
        return new ArrayList<>(
                ChangedFiles.since(
                        getParameters().getRootDirectory().get().getAsFile().toPath(),
                        getParameters().getRef().get()
                )
        );
    }
}
