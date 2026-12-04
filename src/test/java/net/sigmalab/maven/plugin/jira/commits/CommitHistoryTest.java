package net.sigmalab.maven.plugin.jira.commits;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs against real repositories made with the git command line; skipped when git is not installed. */
class CommitHistoryTest {

    @TempDir
    Path dir;

    private TestRepository repo;

    @BeforeAll
    static void gitIsInstalled() {
        assumeTrue(TestRepository.gitAvailable(), "git is not installed");
    }

    @BeforeEach
    void setUp() throws Exception {
        repo = TestRepository.create(dir.resolve("repo").toFile());
    }

    private List<String> subjects(List<CommitHistory.RawCommit> commits) {
        return commits.stream().map(c -> c.message().lines().findFirst().orElse("")).collect(Collectors.toList());
    }

    @Test
    void commitsSincePreviousTag() throws Exception {
        repo.commit("feat: one");
        repo.tag("v1.0");
        repo.commit("fix: two KEY-2");
        repo.commit("feat: three\n\nBody line\nBREAKING CHANGE: gone");

        CommitHistory history = CommitHistory.in(repo.dir());
        Optional<String> since = history.previousTag("v*");

        assertThat(since, is(Optional.of("v1.0")));
        List<CommitHistory.RawCommit> commits = history.commits(since.get());
        assertThat(subjects(commits), contains("feat: three", "fix: two KEY-2"));
        assertThat(commits.get(0).message(), is("feat: three\n\nBody line\nBREAKING CHANGE: gone"));
        assertThat(commits.get(0).hash().length(), is(40));
    }

    @Test
    void tagOnHeadIsSkipped() throws Exception {
        repo.commit("feat: one");
        repo.tag("v1.0");
        repo.commit("fix: two");
        repo.tag("v1.1");

        assertThat(CommitHistory.in(repo.dir()).previousTag("v*"), is(Optional.of("v1.0")));
    }

    @Test
    void tagPatternIsHonoured() throws Exception {
        repo.commit("feat: one");
        repo.tag("v1.0");
        repo.commit("fix: two");
        repo.tag("nightly-5");
        repo.commit("fix: three");

        assertThat(CommitHistory.in(repo.dir()).previousTag("v*"), is(Optional.of("v1.0")));
        assertThat(CommitHistory.in(repo.dir()).previousTag("nightly-*"), is(Optional.of("nightly-5")));
    }

    @Test
    void withoutTagsAllHistory() throws Exception {
        repo.commit("feat: one");
        repo.commit("fix: two");

        CommitHistory history = CommitHistory.in(repo.dir());
        assertThat(history.previousTag("v*"), is(Optional.empty()));
        assertThat(subjects(history.commits(null)), contains("fix: two", "feat: one"));
    }

    @Test
    void mergesAreSkipped() throws Exception {
        repo.commit("feat: base");
        repo.tag("v1.0");
        repo.git("checkout", "-q", "-b", "topic");
        repo.commit("feat: on topic");
        repo.git("checkout", "-q", "main");
        repo.commit("fix: on main");
        repo.git("merge", "-q", "--no-ff", "-m", "Merge branch 'topic'", "topic");

        assertThat(subjects(CommitHistory.in(repo.dir()).commits("v1.0")),
                contains("fix: on main", "feat: on topic"));
    }

    @Test
    void sinceASha() throws Exception {
        String first = repo.commit("feat: one");
        repo.commit("fix: two");

        assertThat(subjects(CommitHistory.in(repo.dir()).commits(first)), contains("fix: two"));
    }

    @Test
    void unknownSinceFails() throws Exception {
        repo.commit("feat: one");

        GitException e = assertThrows(GitException.class, () -> CommitHistory.in(repo.dir()).commits("v9.9"));
        assertThat(e.getMessage(), is("'v9.9' is not a tag, branch or commit of this repository"));
    }

    @Test
    void notARepositoryFails() {
        File plain = dir.resolve("plain").toFile();
        plain.mkdirs();

        GitException e = assertThrows(GitException.class, () -> CommitHistory.in(plain).previousTag("v*"));
        assertThat(e.getMessage(), containsString("not a git repository"));
    }

    @Test
    void shallowClone() throws Exception {
        repo.commit("feat: one");
        repo.commit("fix: two");
        File clone = dir.resolve("clone").toFile();
        repo.git("clone", "-q", "--depth", "1", "file://" + repo.dir().getAbsolutePath(), clone.getAbsolutePath());

        assertThat(CommitHistory.in(repo.dir()).isShallow(), is(false));
        assertThat(CommitHistory.in(clone).isShallow(), is(true));
    }
}
