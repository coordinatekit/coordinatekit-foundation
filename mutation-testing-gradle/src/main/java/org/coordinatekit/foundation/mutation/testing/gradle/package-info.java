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

/**
 * The Gradle plugin that runs PITest on the classes a change touches, across a multi-module build.
 *
 * <p>
 * {@link org.coordinatekit.foundation.mutation.testing.gradle.MutationTestingPlugin} is applied to
 * the root project under the id {@code org.coordinatekit.foundation.mutation-testing}. It reacts to
 * {@code info.solidsoft.pitest} in every project that applies it, registers the
 * {@code mutationTestChanged} task, and narrows the {@code pitest} tasks when one of the
 * {@code mutationTesting.changedSince}, {@code mutationTesting.classesFile}, and
 * {@code mutationTesting.targetClasses} properties is set. README.md has the recipe.
 */
@NullMarked
package org.coordinatekit.foundation.mutation.testing.gradle;

import org.jspecify.annotations.NullMarked;
