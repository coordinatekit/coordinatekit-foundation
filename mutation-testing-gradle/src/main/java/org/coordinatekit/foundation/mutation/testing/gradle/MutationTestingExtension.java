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

import org.gradle.api.provider.ListProperty;

/**
 * The {@code mutationTesting} block, which holds what a build can tell the selection about its own
 * conventions.
 *
 * <pre>
 * {@code
 * mutationTesting {
 *     testSuffixes = ["Test", "IT"]
 * }
 * }
 * </pre>
 */
public abstract class MutationTestingExtension {
    /** Instantiated by Gradle, which generates the implementation of every property below. */
    public MutationTestingExtension() {}

    /**
     * The suffixes that mark a test of a class. Under {@code mutationTesting.changedSince}, a changed
     * test named with one of them selects the main class of the same module and package whose name is
     * what remains without the suffix. Defaults to {@code ["Test"]}.
     *
     * @return the test class suffixes
     */
    public abstract ListProperty<String> getTestSuffixes();
}
