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

import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Maps changed files or class names to the classes to mutate in each module. Everything it needs
 * arrives as an argument, and the one question it asks of the disk, whether a file exists, is a
 * predicate.
 *
 * <p>
 * A class is named the way PITest names it, such as {@code com.example.Outer$Inner}. A module owns
 * a class when a directory of any of its main source sets holds the file that declares the
 * outermost type.
 */
final class ClassSelection {
    /**
     * A module as the mapping sees it. Every path is absolute or every path is relative to one place,
     * with {@code /} as the separator and no trailing {@code /}.
     *
     * @param path the Gradle project path, such as {@code :group:module}
     * @param mainDirectories the Java source directories of every main source set
     * @param testDirectories the Java source directories of every test source set
     */
    record SourceModule(String path, List<String> mainDirectories, List<String> testDirectories) {}

    /** The extension of a Java source file. */
    private static final String JAVA = ".java";

    private ClassSelection() {}

    /**
     * Records a class as selected in a module.
     *
     * @param selected the selection so far
     * @param module the module
     * @param name the class name
     */
    private static void add(Map<String, SortedSet<String>> selected, SourceModule module, String name) {
        selected.computeIfAbsent(module.path(), path -> new TreeSet<>()).add(name);
    }

    /**
     * Selects the classes that changed files stand for. A file in a main source directory selects its
     * class. A file in a test source directory whose class name ends in a test suffix selects the main
     * class of the same module and package named without the suffix, when there is one.
     * {@code package-info.java}, {@code module-info.java}, and any file that is not Java select
     * nothing.
     *
     * @param changedFiles the changed files that still exist
     * @param modules the modules that can be selected
     * @param testSuffixes the suffixes that mark a test of a class
     * @param isFile whether a path names a file
     * @return the class names by module path, leaving out a module that owns none
     */
    static Map<String, SortedSet<String>> fromChangedFiles(
            Collection<String> changedFiles,
            List<SourceModule> modules,
            List<String> testSuffixes,
            Predicate<String> isFile
    ) {
        Map<String, SortedSet<String>> selected = new TreeMap<>();
        for (SourceModule module : modules) {
            for (String file : changedFiles) {
                for (String directory : module.mainDirectories()) {
                    String source = sourceName(file, directory);
                    if (source != null) {
                        add(selected, module, source.replace('/', '.'));
                    }
                }
                for (String directory : module.testDirectories()) {
                    String test = sourceName(file, directory);
                    if (test == null) {
                        continue;
                    }
                    String simpleName = test.substring(test.lastIndexOf('/') + 1);
                    for (String suffix : testSuffixes) {
                        if (simpleName.length() <= suffix.length() || !simpleName.endsWith(suffix)) {
                            continue;
                        }
                        String subject = test.substring(0, test.length() - suffix.length());
                        if (holds(module, subject, isFile)) {
                            add(selected, module, subject.replace('/', '.'));
                        }
                    }
                }
            }
        }
        return selected;
    }

    /**
     * Selects the listed classes that the build has. A name that no module owns is ignored. A pattern
     * goes to every module, as it does in {@link #fromTargetClasses}.
     *
     * @param names the class names and patterns
     * @param modules the modules that can be selected
     * @param isFile whether a path names a file
     * @return the names and patterns by module path, leaving out a module that gets none
     */
    static Map<String, SortedSet<String>> fromListedClasses(
            Collection<String> names,
            List<SourceModule> modules,
            Predicate<String> isFile
    ) {
        Map<String, SortedSet<String>> selected = new TreeMap<>();
        for (String name : names) {
            for (SourceModule module : isPattern(name) ? modules : owners(name, modules, isFile)) {
                add(selected, module, name);
            }
        }
        return selected;
    }

    /**
     * Selects the classes a {@code mutationTesting.targetClasses} value names. A name goes to the
     * modules that own it. A pattern, or a name no module owns, goes to every module, which leaves
     * PITest to match it as it would without this plugin.
     *
     * @param value the comma-separated names and patterns
     * @param modules the modules that can be selected
     * @param isFile whether a path names a file
     * @return the names and patterns by module path, leaving out a module that gets none
     */
    static Map<String, SortedSet<String>> fromTargetClasses(
            String value,
            List<SourceModule> modules,
            Predicate<String> isFile
    ) {
        Map<String, SortedSet<String>> selected = new TreeMap<>();
        for (String name : trimmed(Arrays.asList(value.split(",")))) {
            List<SourceModule> owners = owners(name, modules, isFile);
            for (SourceModule module : owners.isEmpty() ? modules : owners) {
                add(selected, module, name);
            }
        }
        return selected;
    }

    /**
     * Whether a module's main sources declare a type.
     *
     * @param module the module
     * @param source the type's path below a source directory, without the extension
     * @param isFile whether a path names a file
     * @return {@code true} if some main source directory holds the file
     */
    private static boolean holds(SourceModule module, String source, Predicate<String> isFile) {
        return module.mainDirectories().stream().anyMatch(directory -> isFile.test(directory + "/" + source + JAVA));
    }

    /**
     * Whether a name is a PITest pattern rather than the name of one class.
     *
     * @param name the name
     * @return {@code true} if it holds a {@code *} or a {@code ?}
     */
    private static boolean isPattern(String name) {
        return name.indexOf('*') >= 0 || name.indexOf('?') >= 0;
    }

    /**
     * Returns the names in a classes file, one per line.
     *
     * @param text the file's content
     * @return the names, without surrounding space and without blank lines
     */
    static List<String> lines(String text) {
        return trimmed(text.lines().toList());
    }

    /**
     * Returns the modules that own a class. A pattern is owned by none.
     *
     * @param name the class name
     * @param modules the modules
     * @param isFile whether a path names a file
     * @return the owning modules, in the order given
     */
    private static List<SourceModule> owners(String name, List<SourceModule> modules, Predicate<String> isFile) {
        if (isPattern(name)) {
            return List.of();
        }
        int nested = name.indexOf('$');
        String source = (nested < 0 ? name : name.substring(0, nested)).replace('.', '/');
        return modules.stream().filter(module -> holds(module, source, isFile)).toList();
    }

    /**
     * Returns the path of a Java type's source file below a source directory.
     *
     * @param file the file
     * @param directory the source directory
     * @return the path without the extension, or {@code null} if the file is elsewhere or declares no
     *         type to mutate
     */
    private static @Nullable String sourceName(String file, String directory) {
        if (!file.startsWith(directory + "/") || !file.endsWith(JAVA)) {
            return null;
        }
        String source = file.substring(directory.length() + 1, file.length() - JAVA.length());
        String simpleName = source.substring(source.lastIndexOf('/') + 1);
        return simpleName.equals("package-info") || simpleName.equals("module-info") ? null : source;
    }

    /**
     * Strips surrounding space from each entry and drops the entries with nothing left.
     *
     * @param entries the entries
     * @return the remaining entries, in the order given
     */
    private static List<String> trimmed(List<String> entries) {
        return entries.stream().map(String::strip).filter(entry -> !entry.isEmpty()).toList();
    }

    /**
     * Adds to each class the pattern that matches its nested classes.
     *
     * @param names the class names
     * @return each name and its {@code name$*} pattern
     */
    static SortedSet<String> withNestedClasses(SortedSet<String> names) {
        SortedSet<String> targets = new TreeSet<>();
        for (String name : names) {
            targets.add(name);
            targets.add(name + "$*");
        }
        return targets;
    }
}
