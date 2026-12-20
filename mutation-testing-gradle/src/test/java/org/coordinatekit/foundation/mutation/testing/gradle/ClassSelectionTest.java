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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Tests {@link ClassSelection} over a build of two modules that exists only as a set of paths: a
 * top-level {@code :app} with a second main source directory, and a nested {@code :group:module}.
 */
class ClassSelectionTest {
    /**
     * One set of changed files and what it selects.
     *
     * @param name what the case shows
     * @param changed the changed files
     * @param suffixes the test class suffixes
     * @param expected the classes by module path
     */
    private record ChangedParameters(
            String name,
            List<String> changed,
            List<String> suffixes,
            Map<String, Set<String>> expected
    ) {}

    /**
     * One line of a classes file and what it selects.
     *
     * @param name what the case shows
     * @param line the listed name
     * @param expected the classes by module path
     */
    private record ListedParameters(String name, String line, Map<String, Set<String>> expected) {}

    /**
     * One {@code mutationTesting.targetClasses} value and what it selects.
     *
     * @param name what the case shows
     * @param value the value
     * @param expected the names by module path
     */
    private record TargetParameters(String name, String value, Map<String, Set<String>> expected) {}

    /** The top-level module. */
    private static final String APP = ":app";

    /** The files the two modules hold. */
    private static final Set<String> FILES = Set.of(
            "app/src/main/java/com/example/Foo.java",
            "app/src/main/java/com/example/package-info.java",
            "app/src/main/java/com/example/Shared.java",
            "app/src/generated/java/com/example/Generated.java",
            "group/module/src/main/java/com/example/group/Bar.java",
            "group/module/src/main/java/com/example/Shared.java"
    );

    /** The nested module. */
    private static final String MODULE = ":group:module";

    /** The two modules. */
    private static final List<ClassSelection.SourceModule> MODULES = List.of(
            new ClassSelection.SourceModule(
                    APP,
                    List.of("app/src/main/java", "app/src/generated/java"),
                    List.of("app/src/test/java")
            ),
            new ClassSelection.SourceModule(
                    MODULE,
                    List.of("group/module/src/main/java"),
                    List.of("group/module/src/test/java")
            )
    );

    static Stream<ChangedParameters> fromChangedFiles__files() {
        List<String> test = List.of("Test");
        return Stream.of(
                new ChangedParameters(
                        "a main class",
                        List.of("app/src/main/java/com/example/Foo.java"),
                        test,
                        Map.of(APP, Set.of("com.example.Foo"))
                ),
                new ChangedParameters(
                        "a nested project",
                        List.of("group/module/src/main/java/com/example/group/Bar.java"),
                        test,
                        Map.of(MODULE, Set.of("com.example.group.Bar"))
                ),
                new ChangedParameters(
                        "a second source directory",
                        List.of("app/src/generated/java/com/example/Generated.java"),
                        test,
                        Map.of(APP, Set.of("com.example.Generated"))
                ),
                new ChangedParameters(
                        "a class in the default package",
                        List.of("app/src/main/java/Root.java"),
                        test,
                        Map.of(APP, Set.of("Root"))
                ),
                new ChangedParameters(
                        "a test of a class",
                        List.of("app/src/test/java/com/example/FooTest.java"),
                        test,
                        Map.of(APP, Set.of("com.example.Foo"))
                ),
                new ChangedParameters(
                        "a test of a class in a second source directory",
                        List.of("app/src/test/java/com/example/GeneratedTest.java"),
                        test,
                        Map.of(APP, Set.of("com.example.Generated"))
                ),
                new ChangedParameters(
                        "a test with no class of its name",
                        List.of("app/src/test/java/com/example/MissingTest.java"),
                        test,
                        Map.of()
                ),
                new ChangedParameters(
                        "a test of a class that another module holds",
                        List.of("app/src/test/java/com/example/group/BarTest.java"),
                        test,
                        Map.of()
                ),
                new ChangedParameters(
                        "a test named only by the suffix",
                        List.of("app/src/test/java/com/example/Test.java"),
                        test,
                        Map.of()
                ),
                new ChangedParameters(
                        "a custom suffix",
                        List.of("app/src/test/java/com/example/FooIT.java"),
                        List.of("Test", "IT"),
                        Map.of(APP, Set.of("com.example.Foo"))
                ),
                new ChangedParameters(
                        "a suffix that is not listed",
                        List.of("app/src/test/java/com/example/FooTest.java"),
                        List.of("IT"),
                        Map.of()
                ),
                new ChangedParameters(
                        "package and module descriptors",
                        List.of(
                                "app/src/main/java/com/example/package-info.java",
                                "app/src/main/java/module-info.java"
                        ),
                        test,
                        Map.of()
                ),
                new ChangedParameters(
                        "files that are not Java sources of a module",
                        List.of("app/src/main/resources/com/example/Foo.java", "app/src/main/java/com/example/Foo.txt"),
                        test,
                        Map.of()
                ),
                new ChangedParameters(
                        "a class and its test across two modules",
                        List.of(
                                "app/src/main/java/com/example/Foo.java",
                                "app/src/test/java/com/example/FooTest.java",
                                "group/module/src/main/java/com/example/Shared.java"
                        ),
                        test,
                        Map.of(APP, Set.of("com.example.Foo"), MODULE, Set.of("com.example.Shared"))
                )
        );
    }

    @MethodSource
    @ParameterizedTest(name = "{0}")
    void fromChangedFiles__files(ChangedParameters parameters) {
        // ACT //
        Map<String, SortedSet<String>> selected = ClassSelection
                .fromChangedFiles(parameters.changed(), MODULES, parameters.suffixes(), FILES::contains);

        // ASSERT //
        assertEquals(parameters.expected(), selected);
    }

    static Stream<ListedParameters> fromListedClasses__names() {
        return Stream.of(
                new ListedParameters("a known class", "com.example.Foo", Map.of(APP, Set.of("com.example.Foo"))),
                new ListedParameters("an unknown class", "com.example.Missing", Map.of()),
                new ListedParameters(
                        "a nested class",
                        "com.example.Foo$Inner",
                        Map.of(APP, Set.of("com.example.Foo$Inner"))
                ),
                new ListedParameters(
                        "a class two modules hold",
                        "com.example.Shared",
                        Map.of(APP, Set.of("com.example.Shared"), MODULE, Set.of("com.example.Shared"))
                ),
                new ListedParameters(
                        "a pattern with a star",
                        "com.example.group.*",
                        Map.of(APP, Set.of("com.example.group.*"), MODULE, Set.of("com.example.group.*"))
                ),
                new ListedParameters(
                        "a pattern with a question mark",
                        "com.example.Fo?",
                        Map.of(APP, Set.of("com.example.Fo?"), MODULE, Set.of("com.example.Fo?"))
                )
        );
    }

    @MethodSource
    @ParameterizedTest(name = "{0}")
    void fromListedClasses__names(ListedParameters parameters) {
        // ACT //
        Map<String, SortedSet<String>> selected = ClassSelection
                .fromListedClasses(List.of(parameters.line()), MODULES, FILES::contains);

        // ASSERT //
        assertEquals(parameters.expected(), selected);
    }

    static Stream<TargetParameters> fromTargetClasses__values() {
        return Stream.of(
                new TargetParameters(
                        "a name goes to its module",
                        "com.example.group.Bar",
                        Map.of(MODULE, Set.of("com.example.group.Bar"))
                ),
                new TargetParameters(
                        "a nested class goes with its outer class",
                        "com.example.Foo$Inner",
                        Map.of(APP, Set.of("com.example.Foo$Inner"))
                ),
                new TargetParameters(
                        "a pattern goes to every module",
                        "com.example.*",
                        Map.of(APP, Set.of("com.example.*"), MODULE, Set.of("com.example.*"))
                ),
                new TargetParameters(
                        "an unknown name goes to every module",
                        "com.example.Missing",
                        Map.of(APP, Set.of("com.example.Missing"), MODULE, Set.of("com.example.Missing"))
                ),
                new TargetParameters(
                        "several names with spaces and an empty entry",
                        " com.example.Foo, ,com.example.group.Bar,",
                        Map.of(APP, Set.of("com.example.Foo"), MODULE, Set.of("com.example.group.Bar"))
                ),
                new TargetParameters("an empty value", "", Map.of())
        );
    }

    @MethodSource
    @ParameterizedTest(name = "{0}")
    void fromTargetClasses__values(TargetParameters parameters) {
        // ACT //
        Map<String, SortedSet<String>> selected = ClassSelection
                .fromTargetClasses(parameters.value(), MODULES, FILES::contains);

        // ASSERT //
        assertEquals(parameters.expected(), selected);
    }

    @Test
    void lines__dropsBlankLinesAndSurroundingSpace() {
        // ACT //
        List<String> names = ClassSelection.lines("com.example.Foo\r\n\n  com.example.Bar  \n \n");

        // ASSERT //
        assertEquals(List.of("com.example.Foo", "com.example.Bar"), names);
    }

    @Test
    void withNestedClasses__addsAPatternForEachName() {
        // ACT //
        SortedSet<String> targets = ClassSelection.withNestedClasses(new TreeSet<>(Set.of("com.example.Foo")));

        // ASSERT //
        assertEquals(Set.of("com.example.Foo", "com.example.Foo$*"), targets);
    }
}
