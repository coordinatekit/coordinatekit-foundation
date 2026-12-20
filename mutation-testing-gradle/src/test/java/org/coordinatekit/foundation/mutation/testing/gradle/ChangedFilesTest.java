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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.jgit.api.CreateBranchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * Tests {@link ChangedFiles} against real repositories that JGit writes into a temporary directory.
 */
class ChangedFilesTest {
    /**
     * Creates a branch at {@code HEAD} and switches to it.
     *
     * @param git the repository
     * @param name the branch name
     * @throws GitAPIException if a Git operation fails
     */
    private static void branch(Git git, String name) throws GitAPIException {
        git.checkout()
                .setCreateBranch(true)
                .setName(name)
                .setUpstreamMode(CreateBranchCommand.SetupUpstreamMode.NOTRACK)
                .call();
    }

    /**
     * Returns the changed files relative to the directory they were asked for from.
     *
     * @param root the top of the work tree
     * @param ref the ref to compare with
     * @return the relative paths, in order
     * @throws IOException if the directory cannot be resolved
     */
    private static List<String> changed(Path root, String ref) throws IOException {
        Path real = root.toRealPath();
        return ChangedFiles.since(root, ref).stream().map(path -> real.relativize(Path.of(path)).toString()).toList();
    }

    /**
     * Stages everything and commits it, unsigned whatever the machine's Git configuration says.
     *
     * @param git the repository
     * @param message the commit message
     * @throws GitAPIException if a Git operation fails
     */
    private static void commit(Git git, String message) throws GitAPIException {
        git.add().addFilepattern(".").call();
        git.commit()
                .setMessage(message)
                .setAuthor("Test", "test@example.com")
                .setCommitter("Test", "test@example.com")
                .setSign(false)
                .call();
    }

    /**
     * Creates a repository whose first branch is {@code main}.
     *
     * @param directory the work tree
     * @return the repository
     * @throws GitAPIException if the repository cannot be created
     */
    private static Git init(Path directory) throws GitAPIException {
        return Git.init().setDirectory(directory.toFile()).setInitialBranch("main").call();
    }

    /**
     * One ref that cannot be compared with.
     *
     * @param name what the case shows
     * @param ref the ref
     */
    private record UnresolvedParameters(String name, String ref) {}

    @Test
    void since__committedStagedUnstagedAndUntracked(@TempDir Path directory) throws GitAPIException, IOException {
        // ARRANGE //
        try (Git git = init(directory)) {
            write(directory, ".gitignore", "Ignored.java\n");
            write(directory, "Committed.java", "a");
            write(directory, "Staged.java", "a");
            write(directory, "Unstaged.java", "a");
            write(directory, "Untouched.java", "a");
            write(directory, "DeletedByCommit.java", "a");
            write(directory, "DeletedOnDisk.java", "a");
            write(directory, "notes.txt", "a");
            commit(git, "base");

            write(directory, "Committed.java", "b");
            write(directory, "Added.java", "b");
            git.rm().addFilepattern("DeletedByCommit.java").call();
            commit(git, "work");
            write(directory, "Staged.java", "b");
            git.add().addFilepattern("Staged.java").call();
            write(directory, "StagedNew.java", "b");
            git.add().addFilepattern("StagedNew.java").call();
            write(directory, "Unstaged.java", "b");
            Files.delete(directory.resolve("DeletedOnDisk.java"));
            write(directory, "deep/er/Untracked.java", "b");
            write(directory, "Ignored.java", "b");
            write(directory, "notes.txt", "b");

            // ACT //
            List<String> changed = changed(directory, "HEAD^1");

            // ASSERT //
            assertEquals(
                    List.of(
                            "Added.java",
                            "Committed.java",
                            "Staged.java",
                            "StagedNew.java",
                            "Unstaged.java",
                            "deep/er/Untracked.java"
                    ),
                    changed
            );
        }
    }

    @Test
    void since__conflictingFile(@TempDir Path directory) throws GitAPIException, IOException {
        // ARRANGE //
        try (Git git = init(directory)) {
            write(directory, "Conflict.java", "a");
            commit(git, "base");
            branch(git, "other");
            write(directory, "Conflict.java", "other");
            commit(git, "other");
            git.checkout().setName("main").call();
            write(directory, "Conflict.java", "main");
            commit(git, "main");
            MergeResult result = git.merge().include(git.getRepository().resolve("other")).call();
            assertEquals(MergeResult.MergeStatus.CONFLICTING, result.getMergeStatus());

            // ACT //
            List<String> changed = changed(directory, "HEAD");

            // ASSERT //
            assertEquals(List.of("Conflict.java"), changed);
        }
    }

    @Test
    void since__depthTwoCloneOfAMergeCommit(@TempDir Path directory) throws GitAPIException, IOException {
        // ARRANGE //
        Path origin = Files.createDirectory(directory.resolve("origin"));
        Path clone = directory.resolve("clone");
        try (Git git = init(origin)) {
            write(origin, "Old.java", "a");
            commit(git, "first");
            write(origin, "Base.java", "a");
            commit(git, "base");
            branch(git, "feature");
            write(origin, "Feature.java", "a");
            commit(git, "feature");
            git.checkout().setName("main").call();
            git.merge()
                    .include(git.getRepository().resolve("feature"))
                    .setFastForward(MergeCommand.FastForwardMode.NO_FF)
                    .setCommit(false)
                    .call();
            commit(git, "merge");
        }
        Git.cloneRepository().setURI(origin.toUri().toString()).setDirectory(clone.toFile()).setDepth(2).call().close();
        assertTrue(Files.exists(clone.resolve(".git/shallow")), "the clone should be shallow");

        // ACT //
        List<String> changed = changed(clone, "HEAD^1");

        // ASSERT //
        assertEquals(List.of("Feature.java"), changed);
    }

    @Test
    void since__failsInABareRepository(@TempDir Path directory) throws GitAPIException {
        // ARRANGE //
        Git.init().setDirectory(directory.toFile()).setBare(true).call().close();

        // ACT //
        GradleException thrown = assertThrows(GradleException.class, () -> ChangedFiles.since(directory, "HEAD"));

        // ASSERT //
        assertTrue(thrown.getMessage().contains("bare repository"), thrown.getMessage());
    }

    @Test
    void since__failsOutsideARepository(@TempDir Path directory) {
        // ACT //
        GradleException thrown = assertThrows(GradleException.class, () -> ChangedFiles.since(directory, "HEAD"));

        // ASSERT //
        assertTrue(thrown.getMessage().contains("not inside a Git repository"), thrown.getMessage());
    }

    @Test
    void since__failsPastTheDepthOfAShallowClone(@TempDir Path directory) throws GitAPIException, IOException {
        // ARRANGE //
        Path origin = Files.createDirectory(directory.resolve("origin"));
        Path clone = directory.resolve("clone");
        try (Git git = init(origin)) {
            write(origin, "Old.java", "a");
            commit(git, "first");
            write(origin, "New.java", "a");
            commit(git, "second");
        }
        Git.cloneRepository().setURI(origin.toUri().toString()).setDirectory(clone.toFile()).setDepth(1).call().close();

        // ACT //
        GradleException thrown = assertThrows(GradleException.class, () -> ChangedFiles.since(clone, "HEAD^1"));

        // ASSERT //
        assertTrue(thrown.getMessage().contains("does not resolve to a commit"), thrown.getMessage());
        assertTrue(thrown.getMessage().contains("fetch depth"), thrown.getMessage());
    }

    static Stream<UnresolvedParameters> since__failsWhenTheRefDoesNotResolve() {
        return Stream.of(
                new UnresolvedParameters("unknown branch", "nowhere"),
                new UnresolvedParameters("empty", ""),
                new UnresolvedParameters("malformed", "HEAD^{nonsense}"),
                new UnresolvedParameters("past the first commit", "HEAD~5"),
                new UnresolvedParameters("a tree rather than a commit", "HEAD^{tree}"),
                new UnresolvedParameters("an object that is not there", "0123456789012345678901234567890123456789")
        );
    }

    @MethodSource
    @ParameterizedTest(name = "{0}")
    void since__failsWhenTheRefDoesNotResolve(UnresolvedParameters parameters, @TempDir Path directory)
            throws GitAPIException, IOException {
        // ARRANGE //
        try (Git git = init(directory)) {
            write(directory, "A.java", "a");
            commit(git, "base");

            // ACT //
            GradleException thrown = assertThrows(
                    GradleException.class,
                    () -> ChangedFiles.since(directory, parameters.ref())
            );

            // ASSERT //
            assertTrue(thrown.getMessage().contains("does not resolve to a commit"), thrown.getMessage());
            assertFalse(thrown.getMessage().contains("fetch depth"), thrown.getMessage());
        }
    }

    @Test
    void since__failsWithoutASharedCommit(@TempDir Path directory) throws GitAPIException, IOException {
        // ARRANGE //
        try (Git git = init(directory)) {
            write(directory, "A.java", "a");
            commit(git, "base");
            git.checkout().setOrphan(true).setName("unrelated").call();
            commit(git, "unrelated");

            // ACT //
            GradleException thrown = assertThrows(GradleException.class, () -> ChangedFiles.since(directory, "main"));

            // ASSERT //
            assertTrue(thrown.getMessage().contains("share no commit"), thrown.getMessage());
            assertFalse(thrown.getMessage().contains("fetch depth"), thrown.getMessage());
        }
    }

    @Test
    void since__ignoresWorkOnTheRefSinceTheBranchLeftIt(@TempDir Path directory) throws GitAPIException, IOException {
        // ARRANGE //
        try (Git git = init(directory)) {
            write(directory, "Shared.java", "a");
            commit(git, "base");
            branch(git, "feature");
            write(directory, "Feature.java", "a");
            commit(git, "feature");
            git.checkout().setName("main").call();
            write(directory, "Shared.java", "b");
            commit(git, "main moves on");
            git.tag().setName("release").setAnnotated(true).setMessage("release").setSigned(false).call();
            git.checkout().setName("feature").call();

            // ACT //
            List<String> sinceBranch = changed(directory, "main");
            List<String> sinceAnnotatedTag = changed(directory, "release");

            // ASSERT //
            assertEquals(List.of("Feature.java"), sinceBranch);
            assertEquals(List.of("Feature.java"), sinceAnnotatedTag);
        }
    }

    @Test
    void since__linkedWorktree(@TempDir Path directory) throws GitAPIException, IOException {
        // ARRANGE //
        Path main = Files.createDirectory(directory.resolve("main"));
        Path worktree = Files.createDirectory(directory.resolve("wt"));
        try (Git git = init(main)) {
            write(main, "Kept.java", "a");
            commit(git, "base");
        }
        Path admin = Files.createDirectories(main.resolve(".git/worktrees/wt"));
        write(worktree, ".git", "gitdir: " + admin.toAbsolutePath() + "\n");
        write(admin, "commondir", "../..\n");
        write(admin, "HEAD", "ref: refs/heads/main\n");
        write(admin, "gitdir", worktree.resolve(".git").toAbsolutePath() + "\n");
        Files.copy(main.resolve(".git/index"), admin.resolve("index"));
        write(worktree, "Kept.java", "a");
        write(worktree, "Linked.java", "a");
        write(main, "MainOnly.java", "a");

        // ACT //
        List<String> changed = changed(worktree, "HEAD");

        // ASSERT //
        assertEquals(List.of("Linked.java"), changed);
    }

    @Test
    void since__rootBelowTheRepository(@TempDir Path directory) throws GitAPIException, IOException {
        // ARRANGE //
        try (Git git = init(directory)) {
            write(directory, "project/Inside.java", "a");
            commit(git, "base");
            write(directory, "project/Inside.java", "b");
            write(directory, "Outside.java", "b");

            // ACT //
            List<String> changed = List.copyOf(ChangedFiles.since(directory.resolve("project"), "HEAD"));

            // ASSERT //
            Path real = directory.toRealPath();
            assertEquals(
                    List.of(real.resolve("Outside.java").toString(), real.resolve("project/Inside.java").toString()),
                    changed
            );
        }
    }

    @Test
    void unresolved__adviceDependsOnShallowness() {
        // ACT //
        String shallow = ChangedFiles.unresolved("main", true);
        String full = ChangedFiles.unresolved("main", false);
        String shallowShared = ChangedFiles.noSharedCommit("main", true);
        String fullShared = ChangedFiles.noSharedCommit("main", false);

        // ASSERT //
        assertTrue(shallow.contains("fetch depth"), shallow);
        assertFalse(full.contains("fetch depth"), full);
        assertTrue(shallowShared.contains("fetch depth"), shallowShared);
        assertFalse(fullShared.contains("fetch depth"), fullShared);
    }

    /**
     * Writes a file, creating the directories above it.
     *
     * @param directory the directory the path starts at
     * @param path the file's path
     * @param content the content
     * @throws IOException if the file cannot be written
     */
    private static void write(Path directory, String path, String content) throws IOException {
        Path file = directory.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
