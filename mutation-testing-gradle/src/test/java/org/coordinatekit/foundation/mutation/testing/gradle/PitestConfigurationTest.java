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

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

/**
 * Tests the decisions {@link PitestConfiguration} makes without a build around it.
 */
class PitestConfigurationTest {
    /**
     * One environment and the thread count it defaults to.
     *
     * @param name what the case shows
     * @param ci whether the build runs on CI
     * @param processors the number of available processors
     * @param expected the default thread count
     */
    private record ThreadsParameters(String name, boolean ci, int processors, int expected) {}

    static Stream<ThreadsParameters> threads__ladder() {
        return Stream.of(
                new ThreadsParameters("CI uses every processor", true, 8, 8),
                new ThreadsParameters("CI with one processor", true, 1, 1),
                new ThreadsParameters("local uses half of an even count", false, 8, 4),
                new ThreadsParameters("local rounds an odd count down", false, 7, 3),
                new ThreadsParameters("local with two processors", false, 2, 1),
                new ThreadsParameters("local never drops below one", false, 1, 1)
        );
    }

    @MethodSource
    @ParameterizedTest(name = "{0}")
    void threads__ladder(ThreadsParameters parameters) {
        // ACT //
        int threads = PitestConfiguration.threads(parameters.ci(), parameters.processors());

        // ASSERT //
        assertEquals(parameters.expected(), threads);
    }
}
