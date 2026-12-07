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
package org.coordinatekit.foundation.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import org.coordinatekit.foundation.architecture.fixtures.ConfigurationFailure;
import org.coordinatekit.foundation.architecture.fixtures.EnvironmentFailure;
import org.coordinatekit.foundation.architecture.fixtures.ExtendsCheckedJdkException;
import org.coordinatekit.foundation.architecture.fixtures.ExtendsCustomException;
import org.coordinatekit.foundation.architecture.fixtures.ExtendsErrorThrowable;
import org.coordinatekit.foundation.architecture.fixtures.ExtendsExceptionDirectlyException;
import org.coordinatekit.foundation.architecture.fixtures.ExtendsIllegalStateException;
import org.coordinatekit.foundation.architecture.fixtures.FixtureFailure;
import org.coordinatekit.foundation.architecture.fixtures.InheritedSerialVersionUidException;
import org.coordinatekit.foundation.architecture.fixtures.InputFailure;
import org.coordinatekit.foundation.architecture.fixtures.InstanceSerialVersionUidException;
import org.coordinatekit.foundation.architecture.fixtures.IntSerialVersionUidException;
import org.coordinatekit.foundation.architecture.fixtures.MalformedInputFailure;
import org.coordinatekit.foundation.architecture.fixtures.MissingInputFailure;
import org.coordinatekit.foundation.architecture.fixtures.MissingSerialVersionUidException;
import org.coordinatekit.foundation.architecture.fixtures.NestedRefinementException;
import org.coordinatekit.foundation.architecture.fixtures.NoMarkerException;
import org.coordinatekit.foundation.architecture.fixtures.NonFinalException;
import org.coordinatekit.foundation.architecture.fixtures.NonFinalSerialVersionUidException;
import org.coordinatekit.foundation.architecture.fixtures.NonFinalWithoutSerialVersionUidException;
import org.coordinatekit.foundation.architecture.fixtures.NonThrowableWithMarker;
import org.coordinatekit.foundation.architecture.fixtures.OrphanFailure;
import org.coordinatekit.foundation.architecture.fixtures.PackagePrivateSerialVersionUidException;
import org.coordinatekit.foundation.architecture.fixtures.PlainClass;
import org.coordinatekit.foundation.architecture.fixtures.RefinedMarkerException;
import org.coordinatekit.foundation.architecture.fixtures.RogueFailure;
import org.coordinatekit.foundation.architecture.fixtures.TruncatedInputFailure;
import org.coordinatekit.foundation.architecture.fixtures.TwoMarkersException;
import org.coordinatekit.foundation.architecture.fixtures.TwoRefinementsException;
import org.coordinatekit.foundation.architecture.fixtures.ValidException;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tests for the factories in {@link ExceptionRules}. Each case imports a few fixtures, evaluates
 * the rules of one factory, and asserts which fixtures their violations name. The markers are the
 * three kind markers, with {@link FixtureFailure} as the base, unless a case says otherwise. A
 * detail test pins the fragments of a message that tell a reader what failed.
 */
class ExceptionRulesTest {
    private static final String BASE = FixtureFailure.class.getName();
    private static final Set<String> MARKERS = names(
            ConfigurationFailure.class,
            EnvironmentFailure.class,
            InputFailure.class
    );
    private static final Set<String> MARKERS_WITH_ORPHAN = names(
            ConfigurationFailure.class,
            EnvironmentFailure.class,
            InputFailure.class,
            OrphanFailure.class
    );

    record FactoryParameters(String name, Supplier<List<ArchRule>> rules, List<String> descriptions) {}

    record MarkerParameters(
            String name,
            Set<String> markers,
            @Nullable String base,
            List<Class<?>> fixtures,
            List<Class<?>> violators
    ) {}

    record RuleParameters(String name, List<Class<?>> fixtures, List<Class<?>> violators) {}

    @MethodSource("factories")
    @ParameterizedTest
    void descriptions(FactoryParameters parameters) {
        // ARRANGE //
        List<ArchRule> rules = parameters.rules().get();

        // ACT //
        List<String> descriptions = rules.stream().map(ArchRule::getDescription).toList();

        // ASSERT //
        assertEquals(parameters.descriptions(), descriptions, parameters.name());
    }

    private static String details(List<ArchRule> rules, Class<?>... fixtures) {
        JavaClasses classes = Fixtures.of(fixtures);
        return rules.stream()
                .flatMap(rule -> rule.evaluate(classes).getFailureReport().getDetails().stream())
                .collect(Collectors.joining("\n"));
    }

    @MethodSource("factories")
    @ParameterizedTest
    void emptyClassesPass(FactoryParameters parameters) {
        // ARRANGE //
        JavaClasses none = Fixtures.of();

        // ACT //
        List<EvaluationResult> results = parameters.rules().get().stream().map(rule -> rule.evaluate(none)).toList();

        // ASSERT //
        assertTrue(results.stream().noneMatch(EvaluationResult::hasViolation), parameters.name());
    }

    private static List<Class<?>> exceptions() {
        return List.of(
                ValidException.class,
                NonFinalException.class,
                ExtendsCustomException.class,
                ExtendsExceptionDirectlyException.class,
                MissingSerialVersionUidException.class,
                PackagePrivateSerialVersionUidException.class,
                NoMarkerException.class,
                TwoMarkersException.class,
                RefinedMarkerException.class,
                TwoRefinementsException.class,
                NestedRefinementException.class,
                ExtendsErrorThrowable.class,
                ExtendsIllegalStateException.class,
                ExtendsCheckedJdkException.class,
                IntSerialVersionUidException.class,
                InstanceSerialVersionUidException.class,
                NonFinalSerialVersionUidException.class,
                InheritedSerialVersionUidException.class,
                NonFinalWithoutSerialVersionUidException.class
        );
    }

    static Stream<FactoryParameters> factories() {
        return Stream.of(
                new FactoryParameters(
                        "hierarchy",
                        () -> List.of(ExceptionRules.hierarchy()),
                        List.of("Throwables should extend a JDK exception other than Exception directly")
                ),
                new FactoryParameters(
                        "markers with a base",
                        () -> ExceptionRules.markers(MARKERS, BASE),
                        List.of(
                                "Throwables should implement exactly one most specific exception marker",
                                "Exception markers should extend " + BASE
                                        + ", and interfaces that extend it should be markers or refine one",
                                "Classes that are not Throwables should not implement an exception marker or a refinement of one"
                        )
                ),
                new FactoryParameters(
                        "markers without a base",
                        () -> ExceptionRules.markers(MARKERS, null),
                        List.of(
                                "Throwables should implement exactly one most specific exception marker",
                                "Classes that are not Throwables should not implement an exception marker or a refinement of one"
                        )
                ),
                new FactoryParameters(
                        "serialization",
                        () -> List.of(ExceptionRules.serialization()),
                        List.of("Throwables should be final and declare a private static final long serialVersionUID")
                )
        );
    }

    static Stream<RuleParameters> hierarchy() {
        return Stream.of(
                new RuleParameters("a JDK runtime exception passes", List.of(ValidException.class), List.of()),
                new RuleParameters(
                        "extending Exception itself violates",
                        List.of(ExtendsExceptionDirectlyException.class),
                        List.of(ExtendsExceptionDirectlyException.class)
                ),
                new RuleParameters(
                        "extending a custom exception violates",
                        List.of(ExtendsCustomException.class),
                        List.of(ExtendsCustomException.class)
                ),
                new RuleParameters(
                        "extending an error violates",
                        List.of(ExtendsErrorThrowable.class),
                        List.of(ExtendsErrorThrowable.class)
                ),
                new RuleParameters(
                        "a JDK exception below RuntimeException passes",
                        List.of(ExtendsIllegalStateException.class),
                        List.of()
                ),
                new RuleParameters(
                        "a checked JDK exception passes",
                        List.of(ExtendsCheckedJdkException.class),
                        List.of()
                ),
                new RuleParameters(
                        "a class that is not a throwable is not selected",
                        List.of(PlainClass.class),
                        List.of()
                ),
                new RuleParameters(
                        "only the violating exceptions are named",
                        plus(exceptions(), PlainClass.class, NonThrowableWithMarker.class),
                        List.of(
                                ExtendsExceptionDirectlyException.class,
                                ExtendsCustomException.class,
                                ExtendsErrorThrowable.class,
                                InheritedSerialVersionUidException.class
                        )
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void hierarchy(RuleParameters parameters) {
        Fixtures.assertViolators(
                List.of(ExceptionRules.hierarchy()),
                parameters.name(),
                parameters.fixtures(),
                parameters.violators()
        );
    }

    @Test
    void hierarchy__detailNamesTheSuperclass() {
        // ARRANGE //
        List<ArchRule> rules = List.of(ExceptionRules.hierarchy());

        // ACT //
        String direct = details(rules, ExtendsExceptionDirectlyException.class);
        String custom = details(rules, ExtendsCustomException.class);

        // ASSERT //
        assertTrue(direct.contains("extends java.lang.Exception, not a JDK exception below Exception"), direct);
        assertTrue(custom.contains("extends " + NonFinalException.class.getName()), custom);
    }

    static Stream<MarkerParameters> markers() {
        return Stream.of(
                new MarkerParameters("one marker passes", MARKERS, null, List.of(ValidException.class), List.of()),
                new MarkerParameters(
                        "a marker inherited from the superclass passes",
                        MARKERS,
                        null,
                        List.of(ExtendsCustomException.class),
                        List.of()
                ),
                new MarkerParameters(
                        "a refinement of a marker passes",
                        MARKERS,
                        null,
                        List.of(RefinedMarkerException.class),
                        List.of()
                ),
                new MarkerParameters(
                        "a second-level refinement of a marker passes",
                        MARKERS,
                        null,
                        List.of(NestedRefinementException.class),
                        List.of()
                ),
                new MarkerParameters(
                        "with a base, a second-level refinement of a marker passes",
                        MARKERS,
                        BASE,
                        List.of(NestedRefinementException.class),
                        List.of()
                ),
                new MarkerParameters(
                        "two refinements of the same marker violate",
                        MARKERS,
                        null,
                        List.of(TwoRefinementsException.class),
                        List.of(TwoRefinementsException.class)
                ),
                new MarkerParameters(
                        "two markers violate",
                        MARKERS,
                        null,
                        List.of(TwoMarkersException.class),
                        List.of(TwoMarkersException.class)
                ),
                new MarkerParameters(
                        "no marker violates",
                        MARKERS,
                        null,
                        List.of(NoMarkerException.class),
                        List.of(NoMarkerException.class)
                ),
                new MarkerParameters(
                        "a class that is not a throwable passes",
                        MARKERS,
                        null,
                        List.of(PlainClass.class),
                        List.of()
                ),
                new MarkerParameters(
                        "a class that is not a throwable and carries a marker violates",
                        MARKERS,
                        null,
                        List.of(NonThrowableWithMarker.class),
                        List.of(NonThrowableWithMarker.class)
                ),
                new MarkerParameters(
                        "a refinement interface is exempt from the non-throwable check",
                        MARKERS,
                        null,
                        List.of(MalformedInputFailure.class),
                        List.of()
                ),
                new MarkerParameters(
                        "a second-level refinement interface is exempt from the non-throwable check",
                        MARKERS,
                        null,
                        List.of(TruncatedInputFailure.class),
                        List.of()
                ),
                new MarkerParameters(
                        "without a base, an interface that extends it is not selected",
                        MARKERS,
                        null,
                        List.of(RogueFailure.class),
                        List.of()
                ),
                new MarkerParameters(
                        "with a base, markers and a refinement pass",
                        MARKERS,
                        BASE,
                        List.of(
                                InputFailure.class,
                                ConfigurationFailure.class,
                                EnvironmentFailure.class,
                                MalformedInputFailure.class,
                                MissingInputFailure.class,
                                TruncatedInputFailure.class
                        ),
                        List.of()
                ),
                new MarkerParameters(
                        "with a base, the base itself is not selected",
                        MARKERS,
                        BASE,
                        List.of(FixtureFailure.class),
                        List.of()
                ),
                new MarkerParameters(
                        "with a base, an interface that extends it without being a marker violates",
                        MARKERS,
                        BASE,
                        List.of(RogueFailure.class),
                        List.of(RogueFailure.class)
                ),
                new MarkerParameters(
                        "with a base, a marker that does not extend it violates",
                        MARKERS_WITH_ORPHAN,
                        BASE,
                        List.of(OrphanFailure.class),
                        List.of(OrphanFailure.class)
                ),
                new MarkerParameters(
                        "with a base, throwables are judged as without one",
                        MARKERS,
                        BASE,
                        List.of(ValidException.class, NoMarkerException.class),
                        List.of(NoMarkerException.class)
                ),
                new MarkerParameters(
                        "only the violating classes are named",
                        MARKERS,
                        BASE,
                        plus(
                                exceptions(),
                                PlainClass.class,
                                NonThrowableWithMarker.class,
                                InputFailure.class,
                                ConfigurationFailure.class,
                                EnvironmentFailure.class,
                                MalformedInputFailure.class,
                                MissingInputFailure.class,
                                TruncatedInputFailure.class,
                                RogueFailure.class
                        ),
                        List.of(
                                TwoMarkersException.class,
                                NoMarkerException.class,
                                TwoRefinementsException.class,
                                NonThrowableWithMarker.class,
                                RogueFailure.class
                        )
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void markers(MarkerParameters parameters) {
        Fixtures.assertViolators(
                ExceptionRules.markers(parameters.markers(), parameters.base()),
                parameters.name(),
                parameters.fixtures(),
                parameters.violators()
        );
    }

    @Test
    void markers__detailNamesTheBaseProblem() {
        // ARRANGE //
        // ACT //
        String orphan = details(ExceptionRules.markers(MARKERS_WITH_ORPHAN, BASE), OrphanFailure.class);
        String rogue = details(ExceptionRules.markers(MARKERS, BASE), RogueFailure.class);

        // ASSERT //
        assertTrue(orphan.contains("is an exception marker but does not extend " + BASE), orphan);
        assertTrue(
                rogue.contains("extends " + BASE + " but is neither an exception marker nor a refinement of one"),
                rogue
        );
    }

    @Test
    void markers__detailNamesTheFamilyMembers() {
        // ARRANGE //
        List<ArchRule> rules = ExceptionRules.markers(MARKERS, BASE);

        // ACT //
        String none = details(rules, NoMarkerException.class);
        String two = details(rules, TwoMarkersException.class);
        String refinements = details(rules, TwoRefinementsException.class);

        // ASSERT //
        assertTrue(none.contains("implements no exception marker"), none);
        assertTrue(two.contains("implements 2 most specific exception markers"), two);
        assertTrue(two.contains(InputFailure.class.getName()), two);
        assertTrue(two.contains(ConfigurationFailure.class.getName()), two);
        assertTrue(refinements.contains(MalformedInputFailure.class.getName()), refinements);
        assertTrue(refinements.contains(MissingInputFailure.class.getName()), refinements);
        assertFalse(refinements.contains(InputFailure.class.getName()), refinements);
    }

    @Test
    void markers__detailNamesTheLeakedMarker() {
        // ARRANGE //
        List<ArchRule> rules = ExceptionRules.markers(MARKERS, BASE);

        // ACT //
        String details = details(rules, NonThrowableWithMarker.class);

        // ASSERT //
        assertTrue(
                details.contains(
                        "is not a Throwable but implements the exception markers [" + InputFailure.class.getName() + "]"
                ),
                details
        );
    }

    private static Set<String> names(Class<?>... classes) {
        return Arrays.stream(classes).map(Class::getName).collect(Collectors.toSet());
    }

    private static List<Class<?>> plus(List<Class<?>> classes, Class<?>... more) {
        return Stream.concat(classes.stream(), Arrays.stream(more)).collect(Collectors.toList());
    }

    static Stream<RuleParameters> serialization() {
        return Stream.of(
                new RuleParameters(
                        "a final exception with a private static final long passes",
                        List.of(ValidException.class),
                        List.of()
                ),
                new RuleParameters(
                        "a non-final exception violates",
                        List.of(NonFinalException.class),
                        List.of(NonFinalException.class)
                ),
                new RuleParameters(
                        "a missing serialVersionUID violates",
                        List.of(MissingSerialVersionUidException.class),
                        List.of(MissingSerialVersionUidException.class)
                ),
                new RuleParameters(
                        "a package-private serialVersionUID violates",
                        List.of(PackagePrivateSerialVersionUidException.class),
                        List.of(PackagePrivateSerialVersionUidException.class)
                ),
                new RuleParameters(
                        "a serialVersionUID typed int violates",
                        List.of(IntSerialVersionUidException.class),
                        List.of(IntSerialVersionUidException.class)
                ),
                new RuleParameters(
                        "an instance serialVersionUID violates",
                        List.of(InstanceSerialVersionUidException.class),
                        List.of(InstanceSerialVersionUidException.class)
                ),
                new RuleParameters(
                        "a non-final serialVersionUID violates",
                        List.of(NonFinalSerialVersionUidException.class),
                        List.of(NonFinalSerialVersionUidException.class)
                ),
                new RuleParameters(
                        "an inherited serialVersionUID does not count",
                        List.of(InheritedSerialVersionUidException.class),
                        List.of(InheritedSerialVersionUidException.class)
                ),
                new RuleParameters(
                        "a non-final exception with no serialVersionUID violates",
                        List.of(NonFinalWithoutSerialVersionUidException.class),
                        List.of(NonFinalWithoutSerialVersionUidException.class)
                ),
                new RuleParameters(
                        "a class that is not a throwable is not selected",
                        List.of(PlainClass.class),
                        List.of()
                ),
                new RuleParameters(
                        "only the violating exceptions are named",
                        plus(exceptions(), PlainClass.class, NonThrowableWithMarker.class),
                        List.of(
                                NonFinalException.class,
                                MissingSerialVersionUidException.class,
                                PackagePrivateSerialVersionUidException.class,
                                IntSerialVersionUidException.class,
                                InstanceSerialVersionUidException.class,
                                NonFinalSerialVersionUidException.class,
                                InheritedSerialVersionUidException.class,
                                NonFinalWithoutSerialVersionUidException.class
                        )
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void serialization(RuleParameters parameters) {
        Fixtures.assertViolators(
                List.of(ExceptionRules.serialization()),
                parameters.name(),
                parameters.fixtures(),
                parameters.violators()
        );
    }

    @Test
    void serialization__detailNamesWhatIsWrong() {
        // ARRANGE //
        List<ArchRule> rules = List.of(ExceptionRules.serialization());

        // ACT //
        String nonFinal = details(rules, NonFinalException.class);
        String missing = details(rules, MissingSerialVersionUidException.class);
        String weak = details(rules, PackagePrivateSerialVersionUidException.class);
        String both = details(rules, NonFinalWithoutSerialVersionUidException.class);

        // ASSERT //
        assertTrue(nonFinal.contains("is not final"), nonFinal);
        assertTrue(missing.contains("declares no serialVersionUID"), missing);
        assertTrue(weak.contains("declares a serialVersionUID that is not private static final long"), weak);
        assertTrue(both.contains("is not final and declares no serialVersionUID"), both);
    }
}
