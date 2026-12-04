# Conventional Commits in Release Notes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** executed inline on 2026-12-04 (all tasks done). The code below is the final code, recorded from the files.

**Goal:** `generate-release-notes` lists the release's conventional commits after the Jira issues, by type, linked to their issues, with the gaps between Jira and git.

**Architecture:** A `commits` package with four single-purpose classes: `Git` runs the git CLI, `CommitHistory` finds the range and reads commits, `ConventionalCommit` parses a message, and `CommitReport` builds the sections and gaps. The mojo builds the report after the Jira search and hands it to the `Generator`, which renders it through two overridable methods.

**Tech Stack:** Java 25, Maven plugin API, git CLI via `ProcessBuilder`, JUnit Jupiter 6, Hamcrest, WireMock 3.

**Spec:** `docs/superpowers/specs/2026-12-04-conventional-commits-design.md`

## Global Constraints

- Off by default (`commits=false`); existing output and expected-output files unchanged.
- Git problems never fail the build: warn and omit commit sections. Configuration errors fail before Jira or git is contacted.
- No new runtime dependency: git is used through its command line.
- Custom `Generator` subclasses keep working without changes.
- `develop` only, released as 0.13.0.

## File Structure

| File | Responsibility |
|---|---|
| `commits/ConventionalCommit.java` | Parse one message |
| `commits/Git.java`, `commits/GitException.java` | Run git, report its errors |
| `commits/CommitHistory.java` | Previous tag, shallow check, commits in a range |
| `commits/CommitReport.java` | Sections, gaps, counts, commit links |
| `formats/Generator.java` (+ Markdown, HTML) | Render the report |
| `GenerateReleaseNotesMojo.java` | Parameters, validation, building the report |

---

### Task 1: Parse conventional commits

**Files:**
- Create/Modify: `src/main/java/net/sigmalab/maven/plugin/jira/commits/ConventionalCommit.java`
- Test: `src/test/java/net/sigmalab/maven/plugin/jira/commits/ConventionalCommitTest.java`

**Interfaces:** Produces: `ConventionalCommit.parse(String hash, String message, String projectKey) -> Optional<ConventionalCommit>`, `ConventionalCommit.issueKeys(String text, String projectKey) -> List<String>`, accessors `hash() shortHash() type() scope() isBreaking() description() issueKeys() header()`.

- [x] **Step 1: Write the failing test**

`src/test/java/net/sigmalab/maven/plugin/jira/commits/ConventionalCommitTest.java`

```java
package net.sigmalab.maven.plugin.jira.commits;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

class ConventionalCommitTest {

    private static final String HASH = "0123456789abcdef0123456789abcdef01234567";

    private static ConventionalCommit parse(String message) {
        return ConventionalCommit.parse(HASH, message, "KEY").orElseThrow();
    }

    @Test
    void typeScopeAndDescription() {
        ConventionalCommit c = parse("feat(pay): card payments KEY-7\n\nLonger body.\n");

        assertThat(c.type(), is("feat"));
        assertThat(c.scope(), is("pay"));
        assertThat(c.description(), is("card payments KEY-7"));
        assertThat(c.isBreaking(), is(false));
        assertThat(c.issueKeys(), contains("KEY-7"));
        assertThat(c.shortHash(), is("0123456"));
        assertThat(c.header(), is("feat(pay): card payments KEY-7"));
    }

    @Test
    void withoutScope() {
        ConventionalCommit c = parse("fix: totals");

        assertThat(c.scope(), is(nullValue()));
        assertThat(c.header(), is("fix: totals"));
    }

    @Test
    void typeIsLowerCased() {
        assertThat(parse("Feat: shout").type(), is("feat"));
    }

    @Test
    void breakingWithBang() {
        ConventionalCommit c = parse("feat(api)!: replace search");

        assertThat(c.isBreaking(), is(true));
        assertThat(c.header(), is("feat(api)!: replace search"));
    }

    @Test
    void breakingWithFooters() {
        assertThat(parse("refactor: drop v1\n\nBREAKING CHANGE: v1 is gone").isBreaking(), is(true));
        assertThat(parse("refactor: drop v1\n\nBREAKING-CHANGE: v1 is gone").isBreaking(), is(true));
        // A footer marks the header as breaking too.
        assertThat(parse("refactor: drop v1\n\nBREAKING CHANGE: v1 is gone").header(), is("refactor!: drop v1"));
        // Only a footer at the start of a line counts.
        assertThat(parse("docs: explain the BREAKING CHANGE: rule").isBreaking(), is(false));
    }

    @Test
    void notConventional() {
        for ( String message : new String[] { "Merge branch 'x'", "WIP", "fix totals", "feat(: broken", "feat:no space",
                "", "  " } ) {
            assertThat(message, ConventionalCommit.parse(HASH, message, "KEY"), is(Optional.empty()));
        }
    }

    @Test
    void issueKeysAnywhereOnceEachInOrder() {
        ConventionalCommit c = parse("fix: KEY-12 and KEY-3\n\nRefs KEY-12, KEY-1 and OTHER-5\nCloses: KEY-40");

        assertThat(c.issueKeys(), contains("KEY-12", "KEY-3", "KEY-1", "KEY-40"));
    }

    @Test
    void keysMustBeWholeAndOfThisProject() {
        assertThat(ConventionalCommit.issueKeys("XKEY-1 KEY-1a KEY- key-2 MYKEY-3", "KEY"), is(empty()));
        assertThat(ConventionalCommit.issueKeys("(KEY-1),[KEY-12]", "KEY"), contains("KEY-1", "KEY-12"));
    }

    @Test
    void shortHashOfShortInput() {
        assertThat(ConventionalCommit.parse("abc", "fix: x", "KEY").orElseThrow().shortHash(), is("abc"));
    }
}
```

- [x] **Step 2: Run it to see it fail**

Run: `./mvnw -B -ntp test -Dtest=ConventionalCommitTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation failure (classes missing) or failing assertions.

- [x] **Step 3: Implement**

`src/main/java/net/sigmalab/maven/plugin/jira/commits/ConventionalCommit.java`

```java
package net.sigmalab.maven.plugin.jira.commits;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A commit message in the <a href="https://www.conventionalcommits.org/en/v1.0.0/">Conventional Commits</a> format,
 * such as {@code feat(api)!: replace search KEY-12}.
 */
public final class ConventionalCommit {

    private static final Pattern HEADER = Pattern.compile(
            "^(?<type>[A-Za-z]+)(\\((?<scope>[^()\\r\\n]*)\\))?(?<breaking>!)?: (?<description>\\S.*)$");

    private static final Pattern BREAKING_FOOTER = Pattern.compile("(?m)^BREAKING[ -]CHANGE: ");

    private final String hash;
    private final String type;
    private final String scope;
    private final boolean breaking;
    private final String description;
    private final List<String> issueKeys;

    private ConventionalCommit(String hash, String type, String scope, boolean breaking, String description,
            List<String> issueKeys) {
        this.hash = hash;
        this.type = type;
        this.scope = scope;
        this.breaking = breaking;
        this.description = description;
        this.issueKeys = issueKeys;
    }

    /**
     * @param hash the commit id
     * @param message the full commit message (subject, body and footers)
     * @param projectKey the Jira project whose issue keys are collected
     * @return the parsed commit, or empty when the subject is not a conventional commit header
     */
    public static Optional<ConventionalCommit> parse(String hash, String message, String projectKey) {
        String subject = message.strip().lines().findFirst().orElse("").strip();
        Matcher header = HEADER.matcher(subject);
        if ( !header.matches() ) {
            return Optional.empty();
        }
        boolean breaking = header.group("breaking") != null || BREAKING_FOOTER.matcher(message).find();
        return Optional.of(new ConventionalCommit(hash, header.group("type").toLowerCase(Locale.ROOT),
                header.group("scope"), breaking, header.group("description").strip(), issueKeys(message, projectKey)));
    }

    /** Issue keys of the project ({@code KEY-123}) in the text, each once, in order of first appearance. */
    public static List<String> issueKeys(String text, String projectKey) {
        Matcher m = Pattern.compile("\\b" + Pattern.quote(projectKey) + "-\\d+\\b").matcher(text);
        List<String> keys = new ArrayList<>();
        while ( m.find() ) {
            if ( !keys.contains(m.group()) ) {
                keys.add(m.group());
            }
        }
        return Collections.unmodifiableList(keys);
    }

    public String hash() {
        return hash;
    }

    /** The first 7 characters of the commit id. */
    public String shortHash() {
        return hash.length() > 7 ? hash.substring(0, 7) : hash;
    }

    /** The type, lower case: feat, fix... */
    public String type() {
        return type;
    }

    /** The scope, or null. */
    public String scope() {
        return scope;
    }

    /** Marked with {@code !} or carrying a {@code BREAKING CHANGE:} / {@code BREAKING-CHANGE:} footer. */
    public boolean isBreaking() {
        return breaking;
    }

    public String description() {
        return description;
    }

    /** Issue keys of the project mentioned anywhere in the message. */
    public List<String> issueKeys() {
        return issueKeys;
    }

    /** {@code type(scope)!: description}, with {@code !} for any breaking commit. */
    public String header() {
        return type + (scope != null ? "(" + scope + ")" : "") + (breaking ? "!" : "") + ": " + description;
    }

    @Override
    public String toString() {
        return shortHash() + " " + header();
    }
}
```

- [x] **Step 4: Run the tests**

Run: `./mvnw -B -ntp test -Dtest=ConventionalCommitTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: all pass.

### Task 2: Read history with the git command line

**Files:**
- Create/Modify: `src/main/java/net/sigmalab/maven/plugin/jira/commits/GitException.java`
- Create/Modify: `src/main/java/net/sigmalab/maven/plugin/jira/commits/Git.java`
- Create/Modify: `src/main/java/net/sigmalab/maven/plugin/jira/commits/CommitHistory.java`
- Test: `src/test/java/net/sigmalab/maven/plugin/jira/commits/TestRepository.java`
- Test: `src/test/java/net/sigmalab/maven/plugin/jira/commits/CommitHistoryTest.java`

**Interfaces:** Produces: `CommitHistory.in(File)`, `isShallow()`, `previousTag(String pattern) -> Optional<String>`, `commits(String since) -> List<CommitHistory.RawCommit>` (record `RawCommit(String hash, String message)`), all throwing `GitException`. Test helper `TestRepository` (public, in the test tree) is reused by Task 4.

- [x] **Step 1: Write the failing test**

`src/test/java/net/sigmalab/maven/plugin/jira/commits/TestRepository.java`

```java
package net.sigmalab.maven.plugin.jira.commits;

import java.io.File;

/** A throwaway git repository for tests, driven through the git command line. */
public final class TestRepository {

    private final File dir;
    private final Git git;

    private TestRepository(File dir) {
        this.dir = dir;
        this.git = new Git(dir);
    }

    public static boolean gitAvailable() {
        try {
            new Git(new File(".")).run("--version");
            return true;
        } catch (GitException e) {
            return false;
        }
    }

    /** An empty repository on branch main, with a local identity and unsigned commits. */
    public static TestRepository create(File dir) throws GitException {
        dir.mkdirs();
        TestRepository repo = new TestRepository(dir);
        repo.git("init", "-q", "-b", "main");
        repo.git("config", "user.name", "Test");
        repo.git("config", "user.email", "test@example.com");
        repo.git("config", "commit.gpgsign", "false");
        repo.git("config", "tag.gpgsign", "false");
        return repo;
    }

    public File dir() {
        return dir;
    }

    /** Commits (allowing an empty commit) and returns the new commit id. */
    public String commit(String message) throws GitException {
        git.run("commit", "-q", "--allow-empty", "-m", message);
        return git.run("rev-parse", "HEAD").strip();
    }

    public void tag(String name) throws GitException {
        git.run("tag", name);
    }

    public String git(String... args) throws GitException {
        return git.run(args);
    }
}
```
`src/test/java/net/sigmalab/maven/plugin/jira/commits/CommitHistoryTest.java`

```java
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
```

- [x] **Step 2: Run it to see it fail**

Run: `./mvnw -B -ntp test -Dtest=CommitHistoryTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation failure (classes missing) or failing assertions.

- [x] **Step 3: Implement**

`src/main/java/net/sigmalab/maven/plugin/jira/commits/GitException.java`

```java
package net.sigmalab.maven.plugin.jira.commits;

/** git is unavailable, or a git command failed; the message carries git's error output. */
public class GitException extends Exception {

    private static final long serialVersionUID = 1L;

    public GitException(String message) {
        super(message);
    }

    public GitException(String message, Throwable cause) {
        super(message, cause);
    }
}
```
`src/main/java/net/sigmalab/maven/plugin/jira/commits/Git.java`

```java
package net.sigmalab.maven.plugin.jira.commits;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Runs the {@code git} command line in a directory. */
final class Git {

    private final File directory;

    Git(File directory) {
        this.directory = directory;
    }

    /**
     * @return git's standard output
     * @throws GitException when git cannot be started or exits with an error (carrying git's error output)
     */
    String run(String... args) throws GitException {
        List<String> command = new ArrayList<>(Arrays.asList("git", "-C", directory.getAbsolutePath()));
        command.addAll(Arrays.asList(args));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().put("GIT_TERMINAL_PROMPT", "0");
        builder.environment().put("LC_ALL", "C");

        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new GitException("git is not available: " + e.getMessage(), e);
        }
        try {
            process.getOutputStream().close();
            CompletableFuture<String> errors = CompletableFuture.supplyAsync(() -> read(process.getErrorStream()));
            String output = read(process.getInputStream());
            int exit = process.waitFor();
            if ( exit != 0 ) {
                throw new GitException("git " + String.join(" ", args) + " failed: " + errors.join().strip());
            }
            return output;
        } catch (IOException e) {
            throw new GitException("git " + String.join(" ", args) + " failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GitException("Interrupted while running git", e);
        } finally {
            process.destroy();
        }
    }

    private static String read(InputStream in) {
        try ( InputStream stream = in ) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }
}
```
`src/main/java/net/sigmalab/maven/plugin/jira/commits/CommitHistory.java`

```java
package net.sigmalab.maven.plugin.jira.commits;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Reads the commits of a release from git: the previous release tag, and the commits since. */
public final class CommitHistory {

    /** A commit as git reports it: its id and full message. */
    public record RawCommit(String hash, String message) {
    }

    private static final String FIELD = "\u001f";
    private static final String RECORD = "\u001e";

    private final Git git;

    CommitHistory(Git git) {
        this.git = git;
    }

    /** The history of the git work tree containing this directory. */
    public static CommitHistory in(File directory) {
        return new CommitHistory(new Git(directory));
    }

    /** Whether the repository is a shallow clone, whose history may be incomplete. */
    public boolean isShallow() throws GitException {
        return "true".equals(git.run("rev-parse", "--is-shallow-repository").strip());
    }

    /**
     * The most recent tag matching the pattern that HEAD descends from, ignoring tags on HEAD itself (so building
     * from a release tag finds the release before it).
     *
     * @param pattern a {@code git describe --match} glob, such as {@code v*}
     * @return the tag, or empty when there is none
     */
    public Optional<String> previousTag(String pattern) throws GitException {
        List<String> args = new ArrayList<>(Arrays.asList("describe", "--tags", "--abbrev=0", "--match", pattern));
        for ( String tagOnHead : git.run("tag", "--points-at", "HEAD").split("\\R") ) {
            if ( !tagOnHead.isBlank() ) {
                args.add("--exclude");
                args.add(tagOnHead.strip());
            }
        }
        args.add("HEAD");
        try {
            return Optional.of(git.run(args.toArray(new String[0])).strip());
        } catch (GitException e) {
            String message = String.valueOf(e.getMessage());
            if ( message.contains("No names found") || message.contains("No tags can describe")
                    || message.contains("cannot describe") ) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /**
     * The commits after {@code since} up to HEAD, newest first, merges excluded.
     *
     * @param since a tag, branch or commit; null for all of HEAD's history
     */
    public List<RawCommit> commits(String since) throws GitException {
        String range = "HEAD";
        if ( since != null ) {
            try {
                git.run("rev-parse", "--verify", "--quiet", since + "^{commit}");
            } catch (GitException e) {
                throw new GitException("'" + since + "' is not a tag, branch or commit of this repository", e);
            }
            range = since + "..HEAD";
        }
        String log = git.run("log", "--no-merges", "--format=%H" + "%x1f" + "%B" + "%x1e", range, "--");
        List<RawCommit> commits = new ArrayList<>();
        for ( String entry : log.split(RECORD) ) {
            String record = entry.strip();
            int separator = record.indexOf(FIELD);
            if ( separator > 0 ) {
                commits.add(new RawCommit(record.substring(0, separator), record.substring(separator + 1).strip()));
            }
        }
        return commits;
    }
}
```

- [x] **Step 4: Run the tests**

Run: `./mvnw -B -ntp test -Dtest=CommitHistoryTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: all pass.

### Task 3: Build the report

**Files:**
- Create/Modify: `src/main/java/net/sigmalab/maven/plugin/jira/commits/CommitReport.java`
- Test: `src/test/java/net/sigmalab/maven/plugin/jira/commits/CommitReportTest.java`

**Interfaces:** Consumes Task 1 and `CommitHistory.RawCommit`. Produces: `CommitReport.parseSections(List<String>) -> Map<String,String>`, `CommitReport.of(List<RawCommit>, String projectKey, List<String> jiraIssueKeys, Map<String,String> sections, String scmUrl)`, `sections()` (record `Section(String title, List<ConventionalCommit> commits)`), `issuesWithoutCommit()`, `commitsWithoutIssue()`, `hasGaps()`, `read()`, `shown()`, `commitUrl(ConventionalCommit) -> Optional<String>`.

- [x] **Step 1: Write the failing test**

`src/test/java/net/sigmalab/maven/plugin/jira/commits/CommitReportTest.java`

```java
package net.sigmalab.maven.plugin.jira.commits;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

class CommitReportTest {

    private static CommitHistory.RawCommit raw(String hash, String message) {
        return new CommitHistory.RawCommit(hash, message);
    }

    private static List<String> headers(CommitReport.Section section) {
        return section.commits().stream().map(ConventionalCommit::header).collect(Collectors.toList());
    }

    private static final List<CommitHistory.RawCommit> COMMITS = List.of(
            raw("a1", "feat(api)!: replace search KEY-12"),
            raw("b2", "feat(pay): card payments KEY-7"),
            raw("c3", "fix(pay): rounding\n\nRefs KEY-7"),
            raw("d4", "feat(ui): dark mode"),
            raw("e5", "fix: totals KEY-3"),
            raw("f6", "chore: tidy KEY-20"),
            raw("g7", "Update readme KEY-21"),
            raw("h8", "docs: no key"));

    @Test
    void sectionsBreakingFirstThenConfiguredOrder() {
        CommitReport report = CommitReport.of(COMMITS, "KEY", List.of("KEY-12", "KEY-7", "KEY-3", "KEY-9"),
                CommitReport.parseSections(null), null);

        assertThat(report.sections().stream().map(CommitReport.Section::title).collect(Collectors.toList()),
                contains("Breaking changes", "Features", "Fixes"));
        assertThat(headers(report.sections().get(0)), contains("feat(api)!: replace search KEY-12"));
        assertThat(headers(report.sections().get(1)), contains("feat(pay): card payments KEY-7", "feat(ui): dark mode"));
        assertThat(headers(report.sections().get(2)), contains("fix(pay): rounding", "fix: totals KEY-3"));
        assertThat(report.read(), is(8));
        assertThat(report.shown(), is(5));
    }

    @Test
    void gapsInBothDirections() {
        CommitReport report = CommitReport.of(COMMITS, "KEY", List.of("KEY-12", "KEY-7", "KEY-3", "KEY-9", "KEY-20", "KEY-21"),
                CommitReport.parseSections(null), null);

        // KEY-20 and KEY-21 are mentioned by hidden or non-conventional commits: not gaps.
        assertThat(report.issuesWithoutCommit(), contains("KEY-9"));
        // Hidden types (docs) are not gaps either.
        assertThat(report.commitsWithoutIssue().stream().map(ConventionalCommit::header).collect(Collectors.toList()),
                contains("feat(ui): dark mode"));
        assertThat(report.hasGaps(), is(true));
    }

    @Test
    void configuredSectionsAndNoGaps() {
        CommitReport report = CommitReport.of(List.of(raw("h8", "docs: guide KEY-1")), "KEY", List.of("KEY-1"),
                CommitReport.parseSections(List.of("docs=Documentation")), null);

        assertThat(report.sections().get(0).title(), is("Documentation"));
        assertThat(report.hasGaps(), is(false));
    }

    @Test
    void emptyReport() {
        CommitReport report = CommitReport.of(List.of(), "KEY", List.of(), CommitReport.parseSections(null), null);

        assertThat(report.sections(), is(empty()));
        assertThat(report.hasGaps(), is(false));
    }

    @Test
    void parseSectionsKeepsOrderAndLowerCasesTypes() {
        Map<String, String> sections = CommitReport.parseSections(Arrays.asList(" Fix = Bug fixes ", "feat=New"));

        assertThat(sections.keySet(), contains("fix", "feat"));
        assertThat(sections.get("fix"), is("Bug fixes"));
    }

    @Test
    void invalidSections() {
        for ( String entry : new String[] { "feat", "=Features", "feat=", " = ", "breaking=Oops" } ) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> CommitReport.parseSections(List.of(entry)), entry);
            assertThat(e.getMessage(), containsString("commitSections"));
        }
    }

    @Test
    void commitLinks() {
        assertThat(CommitReport.commitLinkBase("https://github.com/o/r"), is("https://github.com/o/r/commit/"));
        assertThat(CommitReport.commitLinkBase("https://github.com/o/r.git/"), is("https://github.com/o/r/commit/"));
        assertThat(CommitReport.commitLinkBase("https://gitlab.com/g/p"), is("https://gitlab.com/g/p/-/commit/"));
        assertThat(CommitReport.commitLinkBase("https://gitlab.example.com/g/p"),
                is("https://gitlab.example.com/g/p/-/commit/"));
        assertThat(CommitReport.commitLinkBase("https://bitbucket.org/o/r"), is(nullValue()));
        assertThat(CommitReport.commitLinkBase("scm:git:git@github.com:o/r.git"), is(nullValue()));
        assertThat(CommitReport.commitLinkBase(null), is(nullValue()));

        CommitReport report = CommitReport.of(List.of(raw("abc123", "fix: x")), "KEY", List.of(),
                CommitReport.parseSections(null), "https://github.com/o/r");
        assertThat(report.commitUrl(report.sections().get(0).commits().get(0)),
                is(Optional.of("https://github.com/o/r/commit/abc123")));
    }
}
```

- [x] **Step 2: Run it to see it fail**

Run: `./mvnw -B -ntp test -Dtest=CommitReportTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation failure (classes missing) or failing assertions.

- [x] **Step 3: Implement**

`src/main/java/net/sigmalab/maven/plugin/jira/commits/CommitReport.java`

```java
package net.sigmalab.maven.plugin.jira.commits;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The conventional commits of a release, by section, with the gaps between them and the release's Jira issues.
 */
public final class CommitReport {

    /** Title of the section that collects breaking commits of every type; always first. */
    public static final String BREAKING_CHANGES = "Breaking changes";

    /** Commit type to section title, in order, when none are configured. */
    public static final List<String> DEFAULT_SECTIONS = List.of("feat=Features", "fix=Fixes", "perf=Performance");

    /** A titled list of commits. */
    public record Section(String title, List<ConventionalCommit> commits) {
    }

    private final List<Section> sections;
    private final List<String> issuesWithoutCommit;
    private final List<ConventionalCommit> commitsWithoutIssue;
    private final int read;
    private final int shown;
    private final String commitLinkBase;

    private CommitReport(List<Section> sections, List<String> issuesWithoutCommit,
            List<ConventionalCommit> commitsWithoutIssue, int read, int shown, String commitLinkBase) {
        this.sections = sections;
        this.issuesWithoutCommit = issuesWithoutCommit;
        this.commitsWithoutIssue = commitsWithoutIssue;
        this.read = read;
        this.shown = shown;
        this.commitLinkBase = commitLinkBase;
    }

    /**
     * Parses {@code type=Title} entries into an ordered map of lower-case type to title.
     *
     * @param entries null or empty for {@link #DEFAULT_SECTIONS}
     * @throws IllegalArgumentException for a malformed entry or the reserved type {@code breaking}
     */
    public static Map<String, String> parseSections(List<String> entries) {
        List<String> wanted = entries == null || entries.isEmpty() ? DEFAULT_SECTIONS : entries;
        Map<String, String> sections = new LinkedHashMap<>();
        for ( String entry : wanted ) {
            int eq = entry == null ? -1 : entry.indexOf('=');
            String type = eq > 0 ? entry.substring(0, eq).strip().toLowerCase(Locale.ROOT) : "";
            String title = eq > 0 ? entry.substring(eq + 1).strip() : "";
            if ( type.isEmpty() || title.isEmpty() ) {
                throw new IllegalArgumentException("Invalid commitSections entry '" + entry
                        + "'. Use type=Title, for example feat=Features.");
            }
            if ( "breaking".equals(type) ) {
                throw new IllegalArgumentException("commitSections cannot use the type 'breaking': breaking commits "
                        + "always appear in their own '" + BREAKING_CHANGES + "' section.");
            }
            sections.put(type, title);
        }
        return sections;
    }

    /**
     * @param commits the release's commits as git reports them
     * @param projectKey the Jira project whose issue keys link commits and issues
     * @param jiraIssueKeys the issues of the release in Jira, in their release-note order
     * @param sections commit type to section title, in order (see {@link #parseSections})
     * @param scmUrl the project's SCM URL, used to link commits on GitHub and GitLab; may be null
     */
    public static CommitReport of(List<CommitHistory.RawCommit> commits, String projectKey, List<String> jiraIssueKeys,
            Map<String, String> sections, String scmUrl) {
        Set<String> mentioned = new LinkedHashSet<>();
        List<ConventionalCommit> parsed = new ArrayList<>();
        for ( CommitHistory.RawCommit commit : commits ) {
            mentioned.addAll(ConventionalCommit.issueKeys(commit.message(), projectKey));
            ConventionalCommit.parse(commit.hash(), commit.message(), projectKey).ifPresent(parsed::add);
        }

        List<Section> result = new ArrayList<>();
        List<ConventionalCommit> shownCommits = new ArrayList<>();
        List<ConventionalCommit> breaking = parsed.stream().filter(ConventionalCommit::isBreaking).toList();
        addSection(result, shownCommits, BREAKING_CHANGES, breaking);
        for ( Map.Entry<String, String> section : sections.entrySet() ) {
            addSection(result, shownCommits, section.getValue(), parsed.stream()
                    .filter(c -> !c.isBreaking() && c.type().equals(section.getKey())).toList());
        }

        List<String> issuesWithoutCommit = jiraIssueKeys.stream().filter(k -> !mentioned.contains(k)).toList();
        List<ConventionalCommit> commitsWithoutIssue = shownCommits.stream().filter(c -> c.issueKeys().isEmpty())
                .toList();
        return new CommitReport(Collections.unmodifiableList(result), issuesWithoutCommit, commitsWithoutIssue,
                commits.size(), shownCommits.size(), commitLinkBase(scmUrl));
    }

    private static void addSection(List<Section> sections, List<ConventionalCommit> shown, String title,
            List<ConventionalCommit> commits) {
        if ( !commits.isEmpty() ) {
            sections.add(new Section(title, commits));
            shown.addAll(commits);
        }
    }

    /**
     * The prefix of commit links for a GitHub or GitLab project URL, such as
     * {@code https://github.com/o/r/commit/}; null for other or missing URLs.
     */
    static String commitLinkBase(String scmUrl) {
        if ( scmUrl == null || !scmUrl.strip().matches("https?://.+") ) {
            return null;
        }
        String url = scmUrl.strip().replaceFirst("/+$", "").replaceFirst("\\.git$", "");
        String host = url.replaceFirst("https?://", "").replaceFirst("/.*", "").toLowerCase(Locale.ROOT);
        if ( host.equals("github.com") ) {
            return url + "/commit/";
        }
        if ( host.equals("gitlab.com") || host.startsWith("gitlab.") ) {
            return url + "/-/commit/";
        }
        return null;
    }

    /** Non-empty sections, breaking changes first, then in configured order. */
    public List<Section> sections() {
        return sections;
    }

    /** Release issues from Jira that no commit in the range mentions. */
    public List<String> issuesWithoutCommit() {
        return issuesWithoutCommit;
    }

    /** Shown commits that mention no issue of the project. */
    public List<ConventionalCommit> commitsWithoutIssue() {
        return commitsWithoutIssue;
    }

    public boolean hasGaps() {
        return !issuesWithoutCommit.isEmpty() || !commitsWithoutIssue.isEmpty();
    }

    /** Number of commits read from git. */
    public int read() {
        return read;
    }

    /** Number of commits shown in sections. */
    public int shown() {
        return shown;
    }

    /** A link to the commit on GitHub or GitLab, if the project's SCM URL is one. */
    public Optional<String> commitUrl(ConventionalCommit commit) {
        return Optional.ofNullable(commitLinkBase).map(base -> base + commit.hash());
    }
}
```

- [x] **Step 4: Run the tests**

Run: `./mvnw -B -ntp test -Dtest=CommitReportTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: all pass.

### Task 4: Render in the formats and wire into generate-release-notes

**Files:**
- Create/Modify: `src/main/java/net/sigmalab/maven/plugin/jira/formats/Generator.java`
- Create/Modify: `src/main/java/net/sigmalab/maven/plugin/jira/formats/MarkDownGenerator.java`
- Create/Modify: `src/main/java/net/sigmalab/maven/plugin/jira/formats/HtmlGenerator.java`
- Create/Modify: `src/main/java/net/sigmalab/maven/plugin/jira/GenerateReleaseNotesMojo.java`
- Test: `src/test/java/net/sigmalab/maven/plugin/jira/wiremock/ReleaseNoteCommitsTest.java`

**Interfaces:** Consumes Tasks 2 and 3. Produces: `Generator.setCommitReport(CommitReport)`, overridable `addCommitSection(String, List<ConventionalCommit>)` and `addCommitGaps(List<String>, List<ConventionalCommit>)`; mojo parameters `commits`, `commitsSince`, `commitTagPattern`, `commitSections` with setters. Docs: `src/site/markdown/release-notes.md` (Commits section) and `PARAMETER_VALIDATION.md`.

- [x] **Step 1: Write the failing test**

`src/test/java/net/sigmalab/maven/plugin/jira/wiremock/ReleaseNoteCommitsTest.java`

```java
package net.sigmalab.maven.plugin.jira.wiremock;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import net.sigmalab.maven.plugin.jira.GenerateReleaseNotesMojo;
import net.sigmalab.maven.plugin.jira.commits.TestRepository;

/** Conventional commits in release notes: a WireMock Jira plus a real git repository. */
class ReleaseNoteCommitsTest {

    @RegisterExtension
    static WireMockExtension jira = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @TempDir
    Path tempDir;

    private TestRepository repo;
    private String fix;

    @BeforeAll
    static void gitIsInstalled() {
        assumeTrue(TestRepository.gitAvailable(), "git is not installed");
    }

    @BeforeEach
    void setUp() throws Exception {
        String api = jira.baseUrl() + "/rest/api/2";
        String issues = Stream.of("KEY-12:New search API", "KEY-7:Pay by card", "KEY-3:Wrong total", "KEY-9:Update docs")
                .map(s -> {
                    String key = s.substring(0, s.indexOf(':'));
                    String id = key.substring(4);
                    return "{\"id\":\"" + id + "\",\"key\":\"" + key + "\",\"self\":\"" + api + "/issue/" + id
                            + "\",\"expand\":\"\",\"fields\":{\"summary\":\"" + s.substring(s.indexOf(':') + 1) + "\","
                            + "\"issuetype\":{\"self\":\"" + api + "/issuetype/1\",\"id\":\"1\",\"name\":\"Bug\","
                            + "\"subtask\":false,\"description\":\"\",\"iconUrl\":\"" + api + "/i.png\"},"
                            + "\"status\":{\"self\":\"" + api + "/status/1\",\"id\":\"1\",\"name\":\"Done\","
                            + "\"description\":\"\",\"iconUrl\":\"" + api + "/s.png\"},"
                            + "\"project\":{\"self\":\"" + api + "/project/1\",\"id\":\"1\",\"key\":\"KEY\",\"name\":\"K\"},"
                            + "\"created\":\"2026-12-01T10:00:00.000+0000\",\"updated\":\"2026-12-02T10:00:00.000+0000\","
                            + "\"labels\":[],\"fixVersions\":[],\"versions\":[],\"components\":[],\"issuelinks\":[],"
                            + "\"subtasks\":[],\"attachment\":[],\"comment\":{\"comments\":[]},\"worklog\":{\"worklogs\":[]},"
                            + "\"watches\":{\"self\":\"" + api + "/w\",\"watchCount\":0,\"isWatching\":false},"
                            + "\"votes\":{\"self\":\"" + api + "/v\",\"votes\":0,\"hasVoted\":false}}}";
                }).collect(Collectors.joining(","));
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search")).willReturn(okJson(
                "{\"startAt\":0,\"maxResults\":100,\"total\":4,\"names\":{},\"schema\":{},\"issues\":[" + issues + "]}")));

        repo = TestRepository.create(tempDir.resolve("repo").toFile());
        repo.commit("feat: before the release KEY-1");
        repo.tag("v1.0");
        repo.commit("feat(api)!: replace /search KEY-12");
        repo.commit("feat(pay): card payments KEY-7");
        repo.commit("feat(ui): dark mode with *stars* and <tags>");
        fix = repo.commit("fix: totals\n\nCloses KEY-3");
        repo.commit("chore: tidy up");
        repo.commit("not conventional at all");
        repo.tag("v1.1"); // building from the release tag: v1.0 is still the previous release
    }

    private GenerateReleaseNotesMojo mojo(String format, File target) {
        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
        mojo.setJiraURL(jira.baseUrl());
        mojo.setJiraProjectKey("KEY");
        mojo.setJiraUser("user");
        mojo.setJiraPassword("secret");
        mojo.setReleaseVersion("1.1");
        mojo.setJqlTemplate("project = ''{0}'' AND fixVersion = ''{1}''");
        mojo.setFormat(format);
        mojo.setTargetFile(target);
        mojo.setCommits(true);
        mojo.setBasedir(repo.dir());
        return mojo;
    }

    private String generate(String format, String scmUrl) throws Exception {
        File target = tempDir.resolve("notes").toFile();
        GenerateReleaseNotesMojo mojo = mojo(format, target);
        mojo.setScmUrl(scmUrl);
        mojo.execute();
        return Files.readString(target.toPath());
    }

    @Test
    void plainText() throws Exception {
        String notes = generate("PlainTextGenerator", null);
        String fixHash = fix.substring(0, 7);

        assertThat(notes, containsString("[KEY-9]\tUpdate docs\n"
                + "\nBreaking changes\n----------------\n- feat(api)!: replace /search KEY-12 "));
        // Newest first, as git log lists them.
        assertThat(notes, containsString("\nFeatures\n--------\n- feat(ui): dark mode with *stars* and <tags> "));
        assertThat(notes, containsString("\n- feat(pay): card payments KEY-7 "));
        assertThat(notes, containsString("\nFixes\n-----\n- fix: totals (KEY-3) " + fixHash + "\n"));
        assertThat(notes, containsString("\nGaps\n----\nIssues without a commit: KEY-9\nCommits without an issue:\n"
                + "- feat(ui): dark mode with *stars* and <tags> "));
        assertThat(notes, not(containsString("before the release")));
        assertThat(notes, not(containsString("chore")));
        assertThat(notes, not(containsString("not conventional")));
    }

    @Test
    void markdownWithGitHubLinks() throws Exception {
        String notes = generate("MarkDownGenerator", "https://github.com/o/r.git");
        String browse = jira.baseUrl() + "/browse/";

        assertThat(notes, containsString("\n## Breaking changes\n\n- feat(api)!: replace /search ["
                + "KEY-12](" + browse + "KEY-12) [`"));
        assertThat(notes, containsString("- fix: totals ([KEY-3](" + browse + "KEY-3)) [`" + fix.substring(0, 7)
                + "`](https://github.com/o/r/commit/" + fix + ")\n"));
        assertThat(notes, containsString("- feat(ui): dark mode with \\*stars\\* and \\<tags\\> [`"));
        assertThat(notes, containsString("\n## Gaps\n\n- Issues without a commit: [KEY-9](" + browse + "KEY-9)\n"
                + "- Commits without an issue:\n  - feat(ui): dark mode"));
    }

    @Test
    void htmlEscapedWithoutCommitLinksForOtherHosts() throws Exception {
        String notes = generate("HtmlGenerator", "https://bitbucket.org/o/r");

        assertThat(notes, containsString("<h2>Fixes</h2>\n<ul>\n<li>fix: totals (<a href=\"" + jira.baseUrl()
                + "/browse/KEY-3\">KEY-3</a>) <code>" + fix.substring(0, 7) + "</code></li>\n</ul>\n"));
        assertThat(notes, containsString("dark mode with *stars* and &lt;tags&gt;"));
        assertThat(notes, endsWith("</body></html>"));
    }

    @Test
    void customSectionsAndExplicitSince() throws Exception {
        File target = tempDir.resolve("notes").toFile();
        GenerateReleaseNotesMojo mojo = mojo("PlainTextGenerator", target);
        mojo.setCommitSections(List.of("chore=Housekeeping"));
        mojo.setCommitsSince(fix);
        mojo.execute();
        String notes = Files.readString(target.toPath());

        assertThat(notes, containsString("\nHousekeeping\n------------\n- chore: tidy up "));
        assertThat(notes, not(containsString("Breaking changes")));
        assertThat(notes, containsString("Issues without a commit: KEY-12, KEY-7, KEY-3, KEY-9\n"));
    }

    @Test
    void notARepositoryOnlyWarns() throws Exception {
        File plain = tempDir.resolve("plain").toFile();
        plain.mkdirs();
        File target = tempDir.resolve("notes").toFile();
        GenerateReleaseNotesMojo mojo = mojo("PlainTextGenerator", target);
        mojo.setBasedir(plain);
        mojo.execute();

        String notes = Files.readString(target.toPath());
        assertThat(notes, containsString("[KEY-9]\tUpdate docs"));
        assertThat(notes, not(containsString("Gaps")));
    }

    @Test
    void invalidSectionsFailBeforeJira() {
        GenerateReleaseNotesMojo mojo = mojo("PlainTextGenerator", tempDir.resolve("notes").toFile());
        mojo.setCommitSections(List.of("breaking=Oops"));

        assertThrows(MojoFailureException.class, mojo::execute);
        assertThat(jira.getAllServeEvents().size(), is(0));
    }

    @Test
    void offByDefault() throws Exception {
        File target = tempDir.resolve("notes").toFile();
        GenerateReleaseNotesMojo mojo = mojo("PlainTextGenerator", target);
        mojo.setCommits(false);
        mojo.execute();

        assertThat(Files.readString(target.toPath()), not(containsString("Features")));
    }
}
```

- [x] **Step 2: Run it to see it fail**

Run: `./mvnw -B -ntp test -Dtest=ReleaseNoteCommitsTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation failure (classes missing) or failing assertions.

- [x] **Step 3: Implement**

Changes to existing files, shown whole as they are after this task:

`src/main/java/net/sigmalab/maven/plugin/jira/formats/Generator.java`

```java
package net.sigmalab.maven.plugin.jira.formats;

import net.sigmalab.maven.plugin.jira.JiraUrl;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.atlassian.jira.rest.client.api.IssueRestClient;
import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.domain.Issue;

import net.sigmalab.maven.plugin.jira.commits.CommitReport;
import net.sigmalab.maven.plugin.jira.commits.ConventionalCommit;
import net.sigmalab.maven.plugin.jira.formats.IssueColumns.Column;

public abstract class Generator {
    private JiraRestClient restClient;
    protected IssueRestClient issueClient;
    private Iterable<Issue> issues;
    private String jiraUrl;
    private String beforeText;
    private String afterText;
    private List<Column> columns = IssueColumns.parse(null);
    private Column groupBy;
    private CommitReport commitReport;
    
    public Generator(JiraRestClient r, Iterable<Issue> i, String u, String b, String a) {
        this.restClient = r;
        this.issues = i;
        this.issueClient = restClient.getIssueClient();
        this.jiraUrl = u;
        this.beforeText = b;
        this.afterText = a;
    }
    
    public abstract String addHeader();
    public abstract String addHorizontalRule();
    public abstract String addTableHeader();
    public abstract String addRow(Issue i);
    public abstract String addTableFooter();
    public abstract String addBeforeText();
    public abstract String addAfterText();
    public abstract String addFooter();
    
    public void output(PrintWriter ps) {
        ps.print(this.addHeader());
        
        // Only print the beforeText if it's been specified (blank counts as not specified).
        if ( hasText(this.getBeforeText()) ) {
            ps.println(this.addBeforeText());
            ps.println(this.addHorizontalRule());
        }
        
        if ( groupBy == null ) {
            printTable(ps, issues);
        } else {
            boolean first = true;
            for ( Map.Entry<String, List<Issue>> group : groups().entrySet() ) {
                if ( !first ) {
                    ps.println();
                }
                first = false;
                ps.println(addGroupHeading(group.getKey()));
                printTable(ps, group.getValue());
            }
        }
        
        if ( commitReport != null ) {
            for ( CommitReport.Section section : commitReport.sections() ) {
                ps.print(addCommitSection(section.title(), section.commits()));
            }
            if ( commitReport.hasGaps() ) {
                ps.print(addCommitGaps(commitReport.issuesWithoutCommit(), commitReport.commitsWithoutIssue()));
            }
        }

        // Only print the afterText if it's been specified (blank counts as not specified).
        if ( hasText(this.getAfterText()) ) {
            ps.println(this.addHorizontalRule());
            ps.println(this.addAfterText());
        }
        
        ps.print(this.addFooter());
    }

    private void printTable(PrintWriter ps, Iterable<Issue> rows) {
        // Deliberately *not* using println() on the table header and footer as
        // this may sometimes be empty.
        ps.print(this.addTableHeader());
        if ( rows != null ) {
            for ( Issue issue : rows ) {
                ps.println(addRow(issue));
            }
        }
        ps.print(this.addTableFooter());
    }

    /** Issues grouped by the {@link #setGroupBy(String) groupBy} column, in order of first appearance. */
    private Map<String, List<Issue>> groups() {
        Map<String, List<Issue>> groups = new LinkedHashMap<>();
        if ( issues != null ) {
            for ( Issue issue : issues ) {
                String value = groupBy.text(issue);
                groups.computeIfAbsent(value.isEmpty() ? NO_GROUP : value, k -> new ArrayList<>()).add(issue);
            }
        }
        return groups;
    }

    /** The group name used for issues whose groupBy field is empty. */
    public static final String NO_GROUP = "(none)";

    /**
     * The heading printed before each group's table when issues are grouped. Formats may override it;
     * the default is the group name.
     */
    public String addGroupHeading(String group) {
        return group;
    }

    /**
     * Sets the columns the built-in formats show, by name (see {@link IssueColumns}).
     * @throws IllegalArgumentException for an unknown column
     */
    public void setColumns(List<String> names) {
        this.columns = IssueColumns.parse(names);
    }

    /**
     * Groups issues by a column's value, such as {@code type}; null or blank for no grouping.
     * @throws IllegalArgumentException for an unknown column
     */
    public void setGroupBy(String name) {
        if ( name == null || name.trim().isEmpty() || "none".equalsIgnoreCase(name.trim()) ) {
            this.groupBy = null;
            return;
        }
        this.groupBy = IssueColumns.parse(java.util.Collections.singletonList(name)).get(0);
    }

    /** The release's conventional commits, printed after the issues; null when not requested. */
    public void setCommitReport(CommitReport commitReport) {
        this.commitReport = commitReport;
    }

    protected CommitReport getCommitReport() {
        return commitReport;
    }

    /**
     * One section of conventional commits, such as Features. Formats may override it; the default is plain text.
     * Printed as is: include line breaks.
     */
    public String addCommitSection(String title, List<ConventionalCommit> commits) {
        StringBuilder text = new StringBuilder("\n").append(title).append('\n').append("-".repeat(title.length()))
                .append('\n');
        for ( ConventionalCommit commit : commits ) {
            text.append("- ").append(commitText(commit, Function.identity(), Function.identity(), ConventionalCommit::shortHash))
                    .append('\n');
        }
        return text.toString();
    }

    /**
     * The gaps between Jira and git: issues no commit mentions, and shown commits that mention no issue. Formats may
     * override it; the default is plain text. Printed as is: include line breaks.
     */
    public String addCommitGaps(List<String> issuesWithoutCommit, List<ConventionalCommit> commitsWithoutIssue) {
        StringBuilder text = new StringBuilder("\nGaps\n----\n");
        if ( !issuesWithoutCommit.isEmpty() ) {
            text.append("Issues without a commit: ").append(String.join(", ", issuesWithoutCommit)).append('\n');
        }
        if ( !commitsWithoutIssue.isEmpty() ) {
            text.append("Commits without an issue:\n");
            for ( ConventionalCommit commit : commitsWithoutIssue ) {
                text.append("- ").append(commitText(commit, Function.identity(), Function.identity(), ConventionalCommit::shortHash))
                        .append('\n');
            }
        }
        return text.toString();
    }

    /**
     * Renders {@code type(scope)!: description (KEY-n) hash}: issue keys in the header are rendered in place with
     * {@code key}, keys found only in the body are listed after it, and plain text goes through {@code escape}.
     *
     * @param escape escapes plain text for the format
     * @param key renders an issue key, such as a link
     * @param hash renders the commit's short hash, given the commit
     */
    protected String commitText(ConventionalCommit commit, Function<String, String> escape, Function<String, String> key,
            Function<ConventionalCommit, String> hash) {
        StringBuilder text = new StringBuilder();
        String header = commit.header();
        List<String> keys = commit.issueKeys();
        int at = 0;
        if ( !keys.isEmpty() ) {
            Pattern anyKey = Pattern.compile("\\b(" + keys.stream().map(Pattern::quote).collect(Collectors.joining("|"))
                    + ")\\b");
            Matcher m = anyKey.matcher(header);
            while ( m.find() ) {
                text.append(escape.apply(header.substring(at, m.start()))).append(key.apply(m.group()));
                at = m.end();
            }
        }
        text.append(escape.apply(header.substring(at)));
        List<String> bodyOnly = keys.stream().filter(k -> !Pattern.compile("\\b" + Pattern.quote(k) + "\\b")
                .matcher(header).find()).collect(Collectors.toList());
        if ( !bodyOnly.isEmpty() ) {
            text.append(" (").append(bodyOnly.stream().map(key).collect(Collectors.joining(", "))).append(')');
        }
        return text.append(' ').append(hash.apply(commit)).toString();
    }

    /** The browser link to an issue, by key. */
    protected String issueUrl(String issueKey) {
        return JiraUrl.parse(jiraUrl).issueUrl(issueKey);
    }

    /** The configured columns, in order. */
    protected List<Column> getColumns() {
        return columns;
    }

    /** All issues in the release notes. */
    protected Iterable<Issue> getIssues() {
        return issues;
    }

    private static boolean hasText(String text) {
        return text != null && !text.trim().isEmpty();
    }

    /** The issue summary, or an empty string when the issue has none. */
    protected static String summaryOf(Issue i) {
        return i.getSummary() != null ? i.getSummary() : "";
    }

    public String getBeforeText() {
        return beforeText;
    }

    public String getAfterText() {
        return afterText;
    }
    
    protected String computeIssueUrl(Issue i) {
        // The Jira URL may be the site root or any project link (/browse/KEY, /projects/KEY, ...).
        return JiraUrl.parse(jiraUrl).issueUrl(i.getKey());
    }
}
```
`src/main/java/net/sigmalab/maven/plugin/jira/formats/MarkDownGenerator.java`

```java
package net.sigmalab.maven.plugin.jira.formats;


import java.util.List;
import java.util.stream.Collectors;

import net.sigmalab.maven.plugin.jira.commits.ConventionalCommit;
import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.domain.Issue;

public class MarkDownGenerator extends Generator {
    static final String HORIZONTAL_RULE = "---";
    
    public MarkDownGenerator(JiraRestClient r, Iterable<Issue> i, String u, String b, String a) {
        super(r, i, u, b, a);
    }

    @Override
    public String addHeader() {
        return "";
    }

    @Override
    public String addRow(Issue i) {
        StringBuilder row = new StringBuilder("|");
        for ( IssueColumns.Column column : getColumns() ) {
            String cell = column.isKey() ? "[" + i.getKey() + "](" + this.computeIssueUrl(i) + ")" : escapeCell(column.text(i));
            row.append(' ').append(cell).append(" |");
        }
        return row.toString();
    }

    /** Keeps a summary inside its table cell: escapes '|' and folds line breaks into spaces. */
    static String escapeCell(String text) {
        return text.replace("\\", "\\\\").replace("|", "\\|").replaceAll("\\R", " ");
    }

    @Override
    public String addBeforeText() {
        return getBeforeText();
    }

    @Override
    public String addAfterText() {
        return getAfterText();
    }

    @Override
    public String addFooter() {
        return "";
    }

    @Override
    public String addGroupHeading(String group) {
        // A blank line ends the previous table and separates the heading from the next one.
        return "### " + escapeCell(group) + "\n";
    }

    @Override
    public String addCommitSection(String title, List<ConventionalCommit> commits) {
        StringBuilder text = new StringBuilder("\n## ").append(escapeInline(title)).append("\n\n");
        for ( ConventionalCommit commit : commits ) {
            text.append("- ").append(markdown(commit)).append('\n');
        }
        return text.toString();
    }

    @Override
    public String addCommitGaps(List<String> issuesWithoutCommit, List<ConventionalCommit> commitsWithoutIssue) {
        StringBuilder text = new StringBuilder("\n## Gaps\n\n");
        if ( !issuesWithoutCommit.isEmpty() ) {
            text.append("- Issues without a commit: ")
                .append(issuesWithoutCommit.stream().map(this::keyLink).collect(Collectors.joining(", "))).append('\n');
        }
        if ( !commitsWithoutIssue.isEmpty() ) {
            text.append("- Commits without an issue:\n");
            for ( ConventionalCommit commit : commitsWithoutIssue ) {
                text.append("  - ").append(markdown(commit)).append('\n');
            }
        }
        return text.toString();
    }

    private String markdown(ConventionalCommit commit) {
        return commitText(commit, MarkDownGenerator::escapeInline, this::keyLink, c -> {
            String hash = "`" + c.shortHash() + "`";
            return getCommitReport().commitUrl(c).map(url -> "[" + hash + "](" + url + ")").orElse(hash);
        });
    }

    private String keyLink(String key) {
        return "[" + escapeInline(key) + "](" + issueUrl(key) + ")";
    }

    /** Escapes Markdown inline syntax in text taken from commits. */
    static String escapeInline(String text) {
        return text.replaceAll("([\\\\`*_\\[\\]<>#|])", "\\\\$1").replaceAll("\\R", " ");
    }

    @Override
    public String addHorizontalRule() {
        return HORIZONTAL_RULE;
    }

    @Override
    public String addTableHeader() {
        StringBuilder titles = new StringBuilder("|");
        StringBuilder rule = new StringBuilder("|");
        for ( IssueColumns.Column column : getColumns() ) {
            String title = column.isKey() ? "ISSUE KEY" : escapeCell(column.title(getIssues())).toUpperCase(java.util.Locale.ROOT);
            titles.append(' ').append(title).append(" |");
            rule.append("-".repeat(title.length() + 2)).append('|');
        }
        return titles + "\n" + rule + "\n";
    }

    @Override
    public String addTableFooter() {
        return "";
    }

}
```
`src/main/java/net/sigmalab/maven/plugin/jira/formats/HtmlGenerator.java`

```java
package net.sigmalab.maven.plugin.jira.formats;


import java.util.List;
import java.util.stream.Collectors;

import net.sigmalab.maven.plugin.jira.commits.ConventionalCommit;
import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.domain.Issue;

public class HtmlGenerator extends Generator {
    static final String HORIZONTAL_RULE = "<hr/>";
    
    public HtmlGenerator(JiraRestClient r, Iterable<Issue> i, String u, String b, String a) {
        super(r, i, u, b, a);
    }

    @Override
    public String addHeader() {
        return "<html><body>";
    }
    
    @Override
    public String addRow(Issue i) {
        StringBuilder row = new StringBuilder("<tr>");
        for ( IssueColumns.Column column : getColumns() ) {
            if ( column.isKey() ) {
                row.append("<td>[<a href=\"").append(escape(this.computeIssueUrl(i))).append("\">")
                   .append(escape(i.getKey())).append("</a>]</td>");
            } else {
                row.append("<td>").append(escape(column.text(i))).append("</td>");
            }
        }
        return row.append("</tr>").toString();
    }

    /**
     * Escapes text taken from Jira for use in HTML content and attribute values. beforeText and
     * afterText are not escaped: they come from the build configuration and may contain markup.
     */
    static String escape(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for ( char c : text.toCharArray() ) {
            switch ( c ) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    @Override
    public String addBeforeText() {
        return "<p>" + getBeforeText() + "</p>";
    }

    @Override
    public String addAfterText() {
        return "<p>" + getAfterText() + "</p>";
    }

    @Override
    public String addFooter() {
        return "</body></html>";
    }

    @Override
    public String addGroupHeading(String group) {
        return "<h3>" + escape(group) + "</h3>";
    }

    @Override
    public String addCommitSection(String title, List<ConventionalCommit> commits) {
        StringBuilder html = new StringBuilder("<h2>").append(escape(title)).append("</h2>\n<ul>\n");
        for ( ConventionalCommit commit : commits ) {
            html.append("<li>").append(html(commit)).append("</li>\n");
        }
        return html.append("</ul>\n").toString();
    }

    @Override
    public String addCommitGaps(List<String> issuesWithoutCommit, List<ConventionalCommit> commitsWithoutIssue) {
        StringBuilder html = new StringBuilder("<h2>Gaps</h2>\n<ul>\n");
        if ( !issuesWithoutCommit.isEmpty() ) {
            html.append("<li>Issues without a commit: ")
                .append(issuesWithoutCommit.stream().map(this::keyLink).collect(Collectors.joining(", ")))
                .append("</li>\n");
        }
        if ( !commitsWithoutIssue.isEmpty() ) {
            html.append("<li>Commits without an issue:\n<ul>\n");
            for ( ConventionalCommit commit : commitsWithoutIssue ) {
                html.append("<li>").append(html(commit)).append("</li>\n");
            }
            html.append("</ul></li>\n");
        }
        return html.append("</ul>\n").toString();
    }

    private String html(ConventionalCommit commit) {
        return commitText(commit, HtmlGenerator::escape, this::keyLink, c -> {
            String hash = "<code>" + escape(c.shortHash()) + "</code>";
            return getCommitReport().commitUrl(c).map(url -> "<a href=\"" + escape(url) + "\">" + hash + "</a>")
                    .orElse(hash);
        });
    }

    private String keyLink(String key) {
        return "<a href=\"" + escape(issueUrl(key)) + "\">" + escape(key) + "</a>";
    }

    @Override
    public String addHorizontalRule() {
        return HORIZONTAL_RULE;
    }

    @Override
    public String addTableHeader() {
        StringBuilder titles = new StringBuilder("<tr>");
        for ( IssueColumns.Column column : getColumns() ) {
            titles.append("<th>").append(escape(column.title(getIssues()))).append("</th>");
        }
        return "<table><thead>\n" + 
               titles.append("</tr>\n") + 
               "</thead>\n" +
               "<tbody>\n";
    }

    @Override
    public String addTableFooter() {
        return "</tbody>\n" +
               "</table>\n";
    }

}
```
`src/main/java/net/sigmalab/maven/plugin/jira/GenerateReleaseNotesMojo.java`

```java
package net.sigmalab.maven.plugin.jira;

import static java.text.MessageFormat.format;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.RestClientException;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.SearchResult;

import net.sigmalab.maven.plugin.jira.commits.CommitHistory;
import net.sigmalab.maven.plugin.jira.commits.CommitReport;
import net.sigmalab.maven.plugin.jira.commits.GitException;
import net.sigmalab.maven.plugin.jira.formats.Generator;
import net.sigmalab.maven.plugin.jira.formats.IssueColumns;

/**
 * Goal that generates release notes based on a version in a JIRA project.
 * 
 * @author George Gastaldi
 * @author dgrierso
 */
@Mojo(name = "generate-release-notes", defaultPhase = LifecyclePhase.DEPLOY)
public class GenerateReleaseNotesMojo extends AbstractJiraMojo {

    /** Issues requested per search call; Jira may return fewer per page than asked for. */
    static final int PAGE_SIZE = 100;

    /**
     * Fields requested from Jira Cloud's /search/jql, which returns only issue ids unless fields are named.
     * The classic search returns the navigable fields by default.
     */
    static final Set<String> CLOUD_SEARCH_FIELDS = Collections.singleton("*navigable");

    /**
     * JQL Template to find issues associated with this version.
     * 
     * Parameter 0 = Project Key
     * Parameter 1 = Fix version
     */
    @Parameter(defaultValue = "project = ''{0}'' AND fixVersion = ''{1}''", required = true)
    String jqlTemplate;

    /**
     * Max number of issues to return
     */
    @Parameter(defaultValue = "500", required = true)
    int maxIssues = 500;  // Default matches @parameter annotation

    /**
     * Released Version
     */
    @Parameter(defaultValue = "${project.version}")
    String releaseVersion;

    /**
     * Target file. Defaults to {@code releaseNotes.<ext>} in the build directory, with the extension
     * matching the format: {@code .txt}, {@code .md} or {@code .html} ({@code .txt} for custom formats).
     */
    @Parameter
    File targetFile;

    /**
     * Directory for the default target file.
     */
    @Parameter(defaultValue = "${project.build.directory}", readonly = true)
    File outputDirectory;

    /**
     * Text to be appended BEFORE all issues details.
     */
    @Parameter
    String beforeText;

    /**
     * Text to be appended AFTER all issues details.
     */
    @Parameter
    String afterText;

    /**
     * Format of the generated release note.
     * 
     * Options are: PlainTextGenerator | MarkDownGenerator | HtmlGenerator
     */
    @Parameter(defaultValue = "PlainTextGenerator")
    String format;

    /**
     * The issue fields shown for each issue by the built-in formats, in order. Built-in columns: key,
     * summary, type, status, priority, resolution, assignee, reporter, components, labels, fixVersions,
     * created, updated, due; any custom field by id, such as customfield_10010. Defaults to key, summary.
     * <p>
     * On the command line: {@code -Djira.releaseNotes.columns=key,type,summary}.
     */
    @Parameter(property = "jira.releaseNotes.columns")
    List<String> columns;

    /**
     * Groups issues into one section per value of this column, such as {@code type} for Bugs, Stories,
     * Tasks... Sections appear in the order their first issue is found. Any column name may be used;
     * not set (or {@code none}) means no grouping.
     */
    @Parameter(property = "jira.releaseNotes.groupBy")
    String groupBy;

    /**
     * Adds the release's conventional commits (https://www.conventionalcommits.org), read with the git command
     * line, after the issues: Breaking changes, then one section per commitSections entry, then the gaps
     * between Jira and git. Git problems (no git, not a repository...) only produce a warning.
     */
    @Parameter(property = "jira.releaseNotes.commits", defaultValue = "false")
    boolean commits;

    /** Start of the commit range (a tag, branch or commit); by default the previous release tag. */
    @Parameter(property = "jira.releaseNotes.commitsSince")
    String commitsSince;

    /** Which tags are release tags, as a git describe --match glob, when finding the previous release. */
    @Parameter(property = "jira.releaseNotes.commitTagPattern", defaultValue = "v*")
    String commitTagPattern = "v*";

    /**
     * Commit type to section title, in order, as type=Title entries. Defaults to feat=Features, fix=Fixes,
     * perf=Performance. Breaking commits of any type always come first, under Breaking changes.
     */
    @Parameter(property = "jira.releaseNotes.commitSections")
    List<String> commitSections;

    /** The project directory, whose git history is read. */
    @Parameter(defaultValue = "${project.basedir}", readonly = true)
    File basedir;

    /** The project's SCM URL, used to link commits on GitHub and GitLab. */
    @Parameter(defaultValue = "${project.scm.url}", readonly = true)
    String scmUrl;

    /**
     * Validates the specific parameters for this mojo
     * 
     * @throws MojoFailureException if validation fails
     */
    private void validateMojoParameters() throws MojoFailureException {
        // Validate releaseVersion
        if (releaseVersion == null || releaseVersion.trim().isEmpty()) {
            throw new MojoFailureException("Release version is required. Please set releaseVersion parameter.");
        }
        
        // Validate jqlTemplate
        if (jqlTemplate == null || jqlTemplate.trim().isEmpty()) {
            throw new MojoFailureException("JQL template is required. Please set jqlTemplate parameter.");
        }
        
        // Validate maxIssues
        if (maxIssues <= 0) {
            throw new MojoFailureException("Maximum number of issues must be greater than zero. Please set a valid maxIssues parameter.");
        }
        
        // Validate format
        if (format == null || format.trim().isEmpty()) {
            throw new MojoFailureException("Format is required. Please set format parameter.");
        }

        // Validate columns and groupBy, so a typo fails before Jira is contacted
        try {
            IssueColumns.parse(columns);
            if ( groupBy != null && !groupBy.trim().isEmpty() && !"none".equalsIgnoreCase(groupBy.trim()) ) {
                IssueColumns.parse(java.util.Collections.singletonList(groupBy));
            }
        } catch (IllegalArgumentException e) {
            throw new MojoFailureException(e.getMessage(), e);
        }

        if ( commits ) {
            if ( commitTagPattern == null || commitTagPattern.trim().isEmpty() ) {
                throw new MojoFailureException("commitTagPattern must not be empty, for example v*.");
            }
            try {
                CommitReport.parseSections(commitSections);
            } catch (IllegalArgumentException e) {
                throw new MojoFailureException(e.getMessage(), e);
            }
        }

        // Validate targetFile, defaulting it from the build directory and the format
        if (targetFile == null) {
            if (outputDirectory == null) {
                throw new MojoFailureException("Target file is required. Please set targetFile parameter.");
            }
            targetFile = new File(outputDirectory, "releaseNotes." + defaultExtension(format));
        }
    }

    static String defaultExtension(String format) {
        switch ( format ) {
            case "MarkDownGenerator": return "md";
            case "HtmlGenerator":     return "html";
            default:                  return "txt";
        }
    }

    @Override
    public void doExecute(JiraRestClient jiraRestClient) throws MojoFailureException {
        // Validate mojo-specific parameters
        validateMojoParameters();
        
        getLog().info("Generating release note ...");
        
        List<Issue> issues = getIssues(jiraRestClient);
        getLog().info("Found " + issues.size() + " issues.");
        commitReport = commits ? readCommits(issues) : null;

        try {
            output(jiraRestClient, issues);
        }
        catch ( IOException e ) {
            throw new MojoFailureException("Unable to generate release notes", e);
        }
    }

    /**
     * Recover issues from JIRA based on JQL Filter, page by page, up to {@link #maxIssues}.
     * 
     * @param restClient
     * @return
     */
    private List<Issue> getIssues(JiraRestClient restClient) throws MojoFailureException {
        String version = releaseVersion.replace("-SNAPSHOT", "");
        String jql = format(jqlTemplate, getJiraProjectKey(), version);
        getLog().info("Searching for issues matching JQL Query: " + jql);

        if ( isJiraCloud() ) {
            return searchCloud(restClient, jql);
        }
        try {
            return searchServer(restClient, jql);
        } catch (RestClientException e) {
            if ( isRemovedSearchApi(e) ) {
                throw new MojoFailureException("Jira rejected the classic search API, which Jira Cloud has removed. "
                        + "If " + getJiraURL() + " is a Jira Cloud site, set <jiraDeployment>cloud</jiraDeployment> "
                        + "(or -Djira.deployment=cloud).", e);
            }
            throw e;
        }
    }

    /** Jira Server / Data Center: /search, paged with startAt. */
    private List<Issue> searchServer(JiraRestClient restClient, String jql) {
        List<Issue> issues = new ArrayList<>();
        int total = 0;
        while ( issues.size() < maxIssues ) {
            int pageSize = Math.min(PAGE_SIZE, maxIssues - issues.size());
            SearchResult page = restClient.getSearchClient().searchJql(jql, pageSize, issues.size(), null).claim();
            total = page.getTotal();

            int received = addUpToMax(issues, page);
            if ( received == 0 || issues.size() >= total ) {
                break;
            }
        }

        if ( total > issues.size() ) {
            warnTruncated(String.valueOf(total), issues.size());
        }
        return issues;
    }

    /** Jira Cloud: /search/jql, paged with nextPageToken; the total is not reported. */
    private List<Issue> searchCloud(JiraRestClient restClient, String jql) {
        List<Issue> issues = new ArrayList<>();
        String nextPageToken = null;
        do {
            int pageSize = Math.min(PAGE_SIZE, maxIssues - issues.size());
            SearchResult page = restClient.getSearchClient()
                    .enhancedSearchJql(jql, pageSize, nextPageToken, CLOUD_SEARCH_FIELDS, null).claim();
            int received = addUpToMax(issues, page);
            nextPageToken = page.getNextPageToken();
            if ( received == 0 ) {
                break;
            }
        } while ( nextPageToken != null && issues.size() < maxIssues );

        if ( nextPageToken != null ) {
            warnTruncated("more than " + issues.size(), issues.size());
        }
        return issues;
    }

    private int addUpToMax(List<Issue> issues, SearchResult page) {
        int received = 0;
        for ( Issue issue : page.getIssues() ) {
            if ( issues.size() >= maxIssues ) {
                break;
            }
            issues.add(issue);
            received++;
        }
        return received;
    }

    private void warnTruncated(String matched, int included) {
        getLog().warn("The search matched " + matched + " issues; only the first " + included
                + " are in the release notes. Raise maxIssues to include more.");
    }

    /** Jira Cloud answers the removed classic search with 410 Gone, or an error pointing at /search/jql. */
    private static boolean isRemovedSearchApi(RestClientException e) {
        boolean gone = e.getStatusCode().isPresent() && e.getStatusCode().get() == 410;
        String message = String.valueOf(e.getMessage());
        return gone || message.contains("search/jql") || message.contains("has been removed");
    }

    private CommitReport commitReport;

    /** The release's commits from git, or null (with a warning) when git cannot provide them. */
    private CommitReport readCommits(List<Issue> issues) {
        File directory = basedir != null ? basedir : new File(".");
        try {
            CommitHistory history = CommitHistory.in(directory);
            if ( history.isShallow() ) {
                getLog().warn("The git repository is a shallow clone, so the previous release tag and older commits may "
                        + "be missing. Fetch the full history, for example actions/checkout with fetch-depth: 0.");
            }
            String since = commitsSince != null && !commitsSince.trim().isEmpty() ? commitsSince.trim()
                    : history.previousTag(commitTagPattern.trim()).orElse(null);
            CommitReport report = CommitReport.of(history.commits(since), getJiraProjectKey(),
                    issues.stream().map(Issue::getKey).collect(java.util.stream.Collectors.toList()),
                    CommitReport.parseSections(commitSections), scmUrl);
            getLog().info("Commits " + (since != null ? "since " + since : "in the whole history") + ": " + report.read()
                    + " read, " + report.shown() + " shown, " + (report.read() - report.shown())
                    + " not shown (not conventional, or a type without a section).");
            if ( report.hasGaps() ) {
                getLog().info(report.issuesWithoutCommit().size() + " issue(s) without a commit, "
                        + report.commitsWithoutIssue().size() + " commit(s) without an issue.");
            }
            return report;
        } catch (GitException e) {
            getLog().warn("Release notes are written without commits: " + e.getMessage());
            return null;
        }
    }

    /**
     * Writes issues to output
     * 
     * @param restClient
     * @param issues
     * @throws IOException
     */
    private void output(JiraRestClient restClient, Iterable<Issue> issues) throws IOException {
        getLog().info("Release notes will be found in: " + targetFile);

        if ( issues == null ) {
            getLog().warn("No Jira issues found.");
        }

        validateOutputFile(targetFile);
        File parent = targetFile.getAbsoluteFile().getParentFile();
        if ( parent != null && !parent.isDirectory() && !parent.mkdirs() ) {
            throw new IOException("Could not create directory " + parent);
        }
        
        try ( OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(targetFile, false), "UTF8");
                PrintWriter ps = new PrintWriter(writer) ) {

            Generator generator = null;
            try {
                // If the format has been specified using a custom class (i.e. has dots from the package name) 
                // then don't prepend our default package location onto the name of the class to be loaded.
                String formatPackage = ( format.contains(".") ? "" : "net.sigmalab.maven.plugin.jira.formats" );
                
                Class<?> clazz = Class.forName(formatPackage + "." + format);
                Constructor<?> constructor = clazz.getConstructor(JiraRestClient.class, Iterable.class, String.class, 
                                                                  String.class, String.class);
                generator = (Generator) constructor.newInstance(restClient, issues, this.getJiraURL(), beforeText, afterText);
                
                getLog().info("Using " + format + " format for release notes.");
            }
            catch ( ClassNotFoundException | NoSuchMethodException e ) {
                String msg = "Could not find class [" + format + "] to generate the release note.";
                getLog().error(msg);
                throw new IOException(msg, e);
            }
            catch ( InstantiationException | IllegalAccessException | IllegalArgumentException
                    | InvocationTargetException e ) {
                String msg = "Could not instantiate an instance of [" + format + "].";
                getLog().error(msg);
                throw new IOException(msg, e);
            }

            // We must have a generator object by this point otherwise we can go
            // no further, so double check and throw an exception if necessary.
            if ( generator == null ) {
                String msg = "No release note generator object created - exiting!";
                getLog().error(msg);
                throw new IOException(msg);
            }

            generator.setColumns(columns);
            generator.setCommitReport(commitReport);
            generator.setGroupBy(groupBy);
            generator.output(ps);
            getLog().info("Release notes generated.");
        }
    }

    private void validateOutputFile(File f) throws IOException {
        // Creates a new file - DOES NOT APPEND - so warn if the file already exists.
        if ( f.exists() && ! f.isDirectory() ) { 
            getLog().warn("Target release notes file already exists - this will be overwritten!");
        }
        else if ( f.isDirectory() ) {
            String errorString = "Target release note filename already exists and is a directory";
            getLog().error(errorString + " - exiting!");
            
            throw new IOException(errorString);
        }
    }

    public String getJqlTemplate() {
        return jqlTemplate;
    }

    public void setJqlTemplate(String jqlTemplate) {
        this.jqlTemplate = jqlTemplate;
    }

    public int getMaxIssues() {
        return maxIssues;
    }

    public void setMaxIssues(int maxIssues) {
        this.maxIssues = maxIssues;
    }

    public String getReleaseVersion() {
        return releaseVersion;
    }

    public void setReleaseVersion(String releaseVersion) {
        this.releaseVersion = releaseVersion;
    }

    public File getTargetFile() {
        return targetFile;
    }

    public void setTargetFile(File targetFile) {
        this.targetFile = targetFile;
    }

    public String getBeforeText() {
        return beforeText;
    }

    public void setBeforeText(String beforeText) {
        this.beforeText = beforeText;
    }

    public String getAfterText() {
        return afterText;
    }

    public void setAfterText(String afterText) {
        this.afterText = afterText;
    }

    public String getFormat() {
        return format;
    }
    
    public void setOutputDirectory(File outputDirectory) {
        this.outputDirectory = outputDirectory;
    }

    public void setFormat(String format) {
        this.format = format;
        
    }
    public void setColumns(List<String> columns) {
        this.columns = columns;
    }

    public void setGroupBy(String groupBy) {
        this.groupBy = groupBy;
    }
    public void setCommits(boolean commits) {
        this.commits = commits;
    }

    public void setCommitsSince(String commitsSince) {
        this.commitsSince = commitsSince;
    }

    public void setCommitTagPattern(String commitTagPattern) {
        this.commitTagPattern = commitTagPattern;
    }

    public void setCommitSections(List<String> commitSections) {
        this.commitSections = commitSections;
    }

    public void setBasedir(File basedir) {
        this.basedir = basedir;
    }

    public void setScmUrl(String scmUrl) {
        this.scmUrl = scmUrl;
    }
}
```

- [x] **Step 4: Run the tests**

Run: `./mvnw -B -ntp test -Dtest=ReleaseNoteCommitsTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: all pass.

### Task 5: Verify and commit

- [x] **Step 1:** `./mvnw -B -ntp clean verify`. Expected: 106 tests and 2 invoker ITs pass.
- [x] **Step 2:** In a scratch Maven project that is a git repository with a `v0.9` tag, run
  `mvn -Djira.deployment=cloud -Djira.releaseNotes.commits=true net.sigmalab.maven.plugins:jira-maven-plugin:0.12.1-SNAPSHOT:generate-release-notes`
  against the fake Jira Cloud. Expected: "Commits since v0.9: 4 read, 3 shown, 1 not shown", Breaking/Features/Fixes/Gaps sections.
- [x] **Step 3:** `./mvnw -B -ntp site` builds with the Commits documentation.
- [x] **Step 4:** Commit: `feat: Conventional commits in release notes`.
