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
        // A module's inherited URL (Maven appends the module path) and links to a branch still find the repository.
        assertThat(CommitReport.commitLinkBase("https://github.com/o/r/my-module"), is("https://github.com/o/r/commit/"));
        assertThat(CommitReport.commitLinkBase("https://github.com/o/r/tree/main"), is("https://github.com/o/r/commit/"));
        assertThat(CommitReport.commitLinkBase("https://github.com/o"), is(nullValue()));
        assertThat(CommitReport.commitLinkBase("https://gitlab.com/g/sub/p/-/tree/main"),
                is("https://gitlab.com/g/sub/p/-/commit/"));
        assertThat(CommitReport.commitLinkBase("https://gitlab.com/g/p/tree/main"), is("https://gitlab.com/g/p/-/commit/"));
        assertThat(CommitReport.commitLinkBase("https://bitbucket.org/o/r"), is(nullValue()));
        assertThat(CommitReport.commitLinkBase("scm:git:git@github.com:o/r.git"), is(nullValue()));
        assertThat(CommitReport.commitLinkBase(null), is(nullValue()));

        CommitReport report = CommitReport.of(List.of(raw("abc123", "fix: x")), "KEY", List.of(),
                CommitReport.parseSections(null), "https://github.com/o/r");
        assertThat(report.commitUrl(report.sections().get(0).commits().get(0)),
                is(Optional.of("https://github.com/o/r/commit/abc123")));
    }
}
