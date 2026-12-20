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

import org.eclipse.jgit.errors.AmbiguousObjectException;
import org.eclipse.jgit.errors.IncorrectObjectTypeException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.errors.RevisionSyntaxException;
import org.eclipse.jgit.lib.IndexDiff;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.filter.RevFilter;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.submodule.SubmoduleWalk;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.filter.PathSuffixFilter;
import org.gradle.api.GradleException;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Lists the Java files that differ between a Git ref and the working tree.
 *
 * <p>
 * The comparison starts at the merge base of {@code HEAD} and the ref, so work that landed on the
 * ref after the branch left it is not counted. For an ancestor of {@code HEAD}, such as
 * {@code HEAD^1}, the merge base is the ref itself. Committed, staged, unstaged, and untracked
 * changes all count, and an ignored file does not. Submodules are ignored, so a change inside one
 * is not seen, and a module whose sources live in a submodule is never selected. The repository is
 * found by searching up from the project directory and never from the environment, so a
 * {@code GIT_DIR} that a Git hook leaves set cannot point the comparison at another repository.
 */
final class ChangedFiles {
    private static final String FETCH_DEPTH_HINT = " In a shallow clone, raise the fetch depth.";

    private ChangedFiles() {}

    /**
     * Returns the commit a name stands for.
     *
     * @param repository the repository
     * @param walk the walk that parses the commit
     * @param name a ref or other revision
     * @return the commit
     * @throws GradleException if the name stands for no commit in this repository
     * @throws IOException if the repository cannot be read
     */
    private static RevCommit commit(Repository repository, RevWalk walk, String name) throws IOException {
        try {
            ObjectId id = repository.resolve(name);
            if (id == null) {
                throw new GradleException(unresolved(name, isShallow(repository)));
            }
            return walk.parseCommit(id);
        } catch (AmbiguousObjectException | IncorrectObjectTypeException | MissingObjectException
                | RevisionSyntaxException e) {
            throw new GradleException(unresolved(name, isShallow(repository)), e);
        }
    }

    /**
     * Compares a commit's tree with the working tree.
     *
     * @param repository the repository
     * @param base the commit
     * @return the absolute paths of the Java files that differ and exist
     * @throws IOException if the repository cannot be read
     */
    private static SortedSet<String> differences(Repository repository, ObjectId base) throws IOException {
        IndexDiff diff = new IndexDiff(repository, base, new FileTreeIterator(repository));
        diff.setIgnoreSubmoduleMode(SubmoduleWalk.IgnoreSubmoduleMode.ALL);
        diff.setFilter(PathSuffixFilter.create(".java"));
        diff.diff();

        Path workTree = repository.getWorkTree().toPath().toRealPath();
        SortedSet<String> paths = new TreeSet<>();
        Stream.of(diff.getAdded(), diff.getChanged(), diff.getModified(), diff.getConflicting(), diff.getUntracked())
                .flatMap(set -> set.stream())
                .map(workTree::resolve)
                .filter(Files::isRegularFile)
                .forEach(path -> paths.add(path.toString().replace(File.separatorChar, '/')));
        return paths;
    }

    /**
     * Tells whether the repository is a shallow clone.
     *
     * @param repository the repository
     * @return {@code true} if the repository records shallow commits
     * @throws IOException if the repository cannot be read
     */
    private static boolean isShallow(Repository repository) throws IOException {
        return !repository.getObjectDatabase().getShallowCommits().isEmpty();
    }

    /**
     * Returns the commit the comparison starts from.
     *
     * @param repository the repository
     * @param ref the ref to compare with
     * @return the merge base of {@code HEAD} and the ref
     * @throws GradleException if either does not resolve or they share no commit
     * @throws IOException if the repository cannot be read
     */
    private static ObjectId mergeBase(Repository repository, String ref) throws IOException {
        try (RevWalk walk = new RevWalk(repository)) {
            walk.setRevFilter(RevFilter.MERGE_BASE);
            walk.markStart(commit(repository, walk, ref));
            walk.markStart(commit(repository, walk, "HEAD"));
            RevCommit base = walk.next();
            if (base == null) {
                throw new GradleException(noSharedCommit(ref, isShallow(repository)));
            }
            return base;
        }
    }

    /**
     * Builds the message for a ref and {@code HEAD} that share no commit.
     *
     * @param ref the ref that was compared with
     * @param shallow whether the repository is a shallow clone
     * @return the message, which advises a deeper fetch only for a shallow clone
     */
    static String noSharedCommit(String ref, boolean shallow) {
        return "HEAD and " + ref + " share no commit, so " + MutationTestingPlugin.CHANGED_SINCE
                + " has nothing to compare with." + (shallow ? FETCH_DEPTH_HINT : "");
    }

    /**
     * Lists the changed Java files that are still on disk, anywhere in the repository.
     *
     * @param root the root project directory, which may sit below the top of its repository
     * @param ref the ref to compare with
     * @return the files' absolute paths, resolved of links, with {@code /} as the separator
     * @throws GradleException if {@code root} is not in a Git repository, the repository is bare, the
     *         ref or {@code HEAD} does not resolve, the two share no commit, or the repository cannot
     *         be read
     */
    static SortedSet<String> since(Path root, String ref) {
        try {
            FileRepositoryBuilder builder = new FileRepositoryBuilder().findGitDir(root.toRealPath().toFile());
            if (builder.getGitDir() == null) {
                throw new GradleException(
                        MutationTestingPlugin.CHANGED_SINCE + " compares with a Git ref, and " + root
                                + " is not inside a Git repository."
                );
            }
            try (Repository repository = builder.build()) {
                if (repository.isBare()) {
                    throw new GradleException(
                            MutationTestingPlugin.CHANGED_SINCE + " needs a work tree, and " + root
                                    + " belongs to a bare repository."
                    );
                }
                return differences(repository, mergeBase(repository, ref));
            }
        } catch (IOException e) {
            throw new GradleException("Could not compare the working tree under " + root + " with " + ref + ".", e);
        }
    }

    /**
     * Builds the message for a name that stands for no commit.
     *
     * @param name the ref or other revision
     * @param shallow whether the repository is a shallow clone
     * @return the message, which advises a deeper fetch only for a shallow clone
     */
    static String unresolved(String name, boolean shallow) {
        return MutationTestingPlugin.CHANGED_SINCE + " is " + name + ", which does not resolve to a commit."
                + (shallow ? FETCH_DEPTH_HINT : "");
    }
}
