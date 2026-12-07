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

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * The {@link ArchRule}s that apply to exceptions, one factory per {@link Rule}.
 *
 * <p>
 * Every {@link Throwable} in the namespace is selected, so no rule here names a package. The
 * markers are given by binary name, so a module's marker interfaces need not be on this module's
 * classpath. The rules under {@link Rule#EXCEPTION_MARKERS} share one vocabulary. A marker is an
 * interface the module names. A refinement is an interface with a marker among its superinterfaces,
 * directly or through another interface. A family is the markers and refinements a class
 * implements, and its most specific members are the ones that no other member extends. For
 * {@code InputFailure}, a marker, and {@code MalformedInputFailure}, a refinement of it, a class
 * that implements {@code MalformedInputFailure} has both in its family and one most specific
 * member. Every rule is created with {@code allowEmptyShould(true)}, so a module with no exceptions
 * passes.
 */
final class ExceptionRules {
    private static final String SERIAL_VERSION_UID = "serialVersionUID";

    private ExceptionRules() {}

    /**
     * Creates the rule that keeps the markers extending the base, and only them.
     *
     * <p>
     * An interface is selected when it is a marker or extends the base, and the base itself is never
     * selected. A marker must extend the base. Any other selected interface must be a refinement.
     *
     * @param markers the binary names of the markers
     * @param base the binary name of the interface every marker extends
     * @return a rule that fails for a marker that does not extend the base and for an interface that
     *         extends the base without being a marker or a refinement
     */
    private static ArchRule baseRule(Set<String> markers, String base) {
        String description = "Exception markers should extend " + base
                + ", and interfaces that extend it should be markers or refine one";
        DescribedPredicate<JavaClass> markerOrDescendantOfBase = DescribedPredicate.describe(
                "are exception markers or extend " + base,
                javaClass -> javaClass.isInterface() && !javaClass.getName().equals(base)
                        && (markers.contains(javaClass.getName()) || javaClass.isAssignableTo(base))
        );
        return classes().that(markerOrDescendantOfBase)
                .should(condition("extend " + base + " only as markers", javaClass -> {
                    if (markers.contains(javaClass.getName())) {
                        return javaClass.isAssignableTo(base) ? Optional.empty()
                                : Optional.of(
                                        javaClass.getName() + " is an exception marker but does not extend " + base
                                );
                    }
                    return refinesMarker(javaClass, markers) ? Optional.empty()
                            : Optional.of(
                                    javaClass.getName() + " extends " + base
                                            + " but is neither an exception marker nor a refinement of one"
                            );
                }))
                .as(description)
                .allowEmptyShould(true);
    }

    /**
     * Creates the condition that a class is final and declares a conforming {@code serialVersionUID}.
     *
     * <p>
     * The problems of one class are reported together in a single violation, so a class that is not
     * final and has no field gets one message that names both. An inherited field does not count,
     * because only the class's own fields are read.
     *
     * @return a condition that reports a violation for every class that is not final or whose
     *         {@code serialVersionUID} is missing or is not {@code private static final long}
     */
    private static ArchCondition<JavaClass> beFinalWithSerialVersionUid() {
        return condition("be final and declare a private static final long serialVersionUID", javaClass -> {
            List<String> problems = new ArrayList<>();
            if (!javaClass.getModifiers().contains(JavaModifier.FINAL)) {
                problems.add("is not final");
            }
            Optional<JavaField> field = javaClass.tryGetField(SERIAL_VERSION_UID);
            if (field.isEmpty()) {
                problems.add("declares no " + SERIAL_VERSION_UID);
            } else if (!field.get()
                    .getModifiers()
                    .containsAll(Set.of(JavaModifier.PRIVATE, JavaModifier.STATIC, JavaModifier.FINAL))
                    || !field.get().getRawType().isEquivalentTo(long.class)) {
                problems.add("declares a " + SERIAL_VERSION_UID + " that is not private static final long");
            }
            return problems.isEmpty() ? Optional.empty()
                    : Optional.of(javaClass.getName() + " " + String.join(" and ", problems));
        });
    }

    /**
     * Creates a condition from a function that describes a violation.
     *
     * <p>
     * Each class gets one event. A class the function accepts is reported as satisfying the condition
     * and the rest are reported with the message the function returns, which should open with the
     * class's full name.
     *
     * @param description what the condition requires, shown in the rule's description
     * @param violation the message for a class that violates the condition, or empty when it conforms
     * @return the condition
     */
    private static ArchCondition<JavaClass> condition(
            String description,
            Function<JavaClass, Optional<String>> violation
    ) {
        return new ArchCondition<>(description) {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                Optional<String> message = violation.apply(javaClass);
                events.add(
                        message.isPresent() ? SimpleConditionEvent.violated(javaClass, message.get())
                                : SimpleConditionEvent.satisfied(javaClass, javaClass.getName() + " conforms")
                );
            }
        };
    }

    /**
     * Creates the rule that every throwable has exactly one most specific marker.
     *
     * @param markers the binary names of the markers
     * @return a rule that fails for a throwable whose family has no member or several most specific
     *         members
     */
    private static ArchRule exactlyOneMostSpecificMarker(Set<String> markers) {
        return classes().that(throwable())
                .should(condition("implement exactly one most specific exception marker", javaClass -> {
                    Set<String> mostSpecific = mostSpecific(family(javaClass, markers));
                    if (mostSpecific.size() == 1) {
                        return Optional.empty();
                    }
                    return Optional.of(
                            mostSpecific.isEmpty() ? javaClass.getName() + " implements no exception marker"
                                    : javaClass.getName() + " implements " + mostSpecific.size()
                                            + " most specific exception markers " + mostSpecific
                    );
                }))
                .as("Throwables should implement exactly one most specific exception marker")
                .allowEmptyShould(true);
    }

    /**
     * Creates the condition that a class extends a JDK exception other than {@code Exception} directly.
     *
     * @return a condition that reports a violation for every class whose superclass is not such an
     *         exception
     */
    private static ArchCondition<JavaClass> extendJdkExceptionDirectly() {
        return condition("extend a JDK exception other than Exception directly", javaClass -> {
            Optional<JavaClass> superclass = javaClass.getRawSuperclass();
            boolean valid = superclass.isPresent() && superclass.get().getPackageName().startsWith("java.")
                    && superclass.get().isAssignableTo(Exception.class)
                    && !superclass.get().isEquivalentTo(Exception.class);
            return valid ? Optional.empty()
                    : Optional.of(
                            javaClass.getName() + " extends " + superclass.map(JavaClass::getName).orElse("nothing")
                                    + ", not a JDK exception below Exception"
                    );
        });
    }

    /**
     * Returns the marker family of a class.
     *
     * @param javaClass the class to look at
     * @param markers the binary names of the markers
     * @return the interfaces the class implements, directly or not, that are markers or refine one
     */
    private static List<JavaClass> family(JavaClass javaClass, Set<String> markers) {
        return javaClass.getAllRawInterfaces()
                .stream()
                .filter(type -> markers.contains(type.getName()) || refinesMarker(type, markers))
                .toList();
    }

    /**
     * Creates the rule behind {@link Rule#EXCEPTION_HIERARCHY}.
     *
     * @return a rule that fails for every throwable whose superclass is not a JDK exception below
     *         {@code Exception}
     */
    static ArchRule hierarchy() {
        return classes().that(throwable())
                .should(extendJdkExceptionDirectly())
                .as("Throwables should extend a JDK exception other than Exception directly")
                .allowEmptyShould(true);
    }

    /**
     * Creates the rules behind {@link Rule#EXCEPTION_MARKERS}.
     *
     * <p>
     * The rules are, in order, the exactly-one check, the base check when a base is given, and the
     * check on classes that are not throwables.
     *
     * @param markers the binary names of the markers
     * @param base the binary name of the interface every marker extends, or {@code null} to leave that
     *        check out
     * @return the rules to evaluate against the production classes
     */
    static List<ArchRule> markers(Set<String> markers, @Nullable String base) {
        List<ArchRule> rules = new ArrayList<>();
        rules.add(exactlyOneMostSpecificMarker(markers));
        if (base != null) {
            rules.add(baseRule(markers, base));
        }
        rules.add(nonThrowablesWithoutMarkers(markers));
        return List.copyOf(rules);
    }

    /**
     * Returns the members of a family that no other member extends.
     *
     * @param family the markers and refinements a class implements
     * @return the binary names of the most specific members, in sorted order
     */
    private static Set<String> mostSpecific(List<JavaClass> family) {
        Set<String> mostSpecific = new TreeSet<>();
        for (JavaClass member : family) {
            boolean extended = family.stream()
                    .anyMatch(
                            other -> !other.getName().equals(member.getName()) && other.getAllRawInterfaces()
                                    .stream()
                                    .anyMatch(type -> type.getName().equals(member.getName()))
                    );
            if (!extended) {
                mostSpecific.add(member.getName());
            }
        }
        return mostSpecific;
    }

    /**
     * Creates the rule that a class which is neither an interface nor a throwable carries no marker.
     *
     * @param markers the binary names of the markers
     * @return a rule that fails for every such class with a member in its family
     */
    private static ArchRule nonThrowablesWithoutMarkers(Set<String> markers) {
        DescribedPredicate<JavaClass> nonThrowableClass = DescribedPredicate.describe(
                "are classes that are not Throwables",
                javaClass -> !javaClass.isInterface() && !javaClass.isAssignableTo(Throwable.class)
        );
        return classes().that(nonThrowableClass)
                .should(condition("implement no exception marker or refinement of one", javaClass -> {
                    Set<String> names = new TreeSet<>();
                    family(javaClass, markers).forEach(member -> names.add(member.getName()));
                    return names.isEmpty() ? Optional.empty()
                            : Optional.of(
                                    javaClass.getName() + " is not a Throwable but implements the exception markers "
                                            + names
                            );
                }))
                .as("Classes that are not Throwables should not implement an exception marker or a refinement of one")
                .allowEmptyShould(true);
    }

    /**
     * Returns whether an interface has a marker among its superinterfaces, directly or through another
     * interface.
     *
     * @param type the interface to look at
     * @param markers the binary names of the markers
     * @return {@code true} when the interface refines a marker
     */
    private static boolean refinesMarker(JavaClass type, Set<String> markers) {
        return type.getAllRawInterfaces().stream().anyMatch(parent -> markers.contains(parent.getName()));
    }

    /**
     * Creates the rule behind {@link Rule#EXCEPTION_SERIALIZATION}.
     *
     * @return a rule that fails for every throwable that is not final or lacks a
     *         {@code private static final long serialVersionUID}
     */
    static ArchRule serialization() {
        return classes().that(throwable())
                .should(beFinalWithSerialVersionUid())
                .as("Throwables should be final and declare a private static final long serialVersionUID")
                .allowEmptyShould(true);
    }

    /**
     * Creates the predicate that selects throwables.
     *
     * @return a predicate that is true for every class assignable to {@link Throwable}
     */
    private static DescribedPredicate<JavaClass> throwable() {
        return JavaClass.Predicates.assignableTo(Throwable.class);
    }
}
