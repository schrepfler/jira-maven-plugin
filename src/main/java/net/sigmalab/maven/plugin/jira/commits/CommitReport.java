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
import java.util.regex.Pattern;
import java.util.regex.Matcher;

/**
 * The conventional commits of a release, by section, with the gaps between them and the release's Jira issues.
 */
public final class CommitReport {

    /** Title of the section that collects breaking commits of every type; always first. */
    public static final String BREAKING_CHANGES = "Breaking changes";

    /** Commit type to section title, in order, when none are configured. */
    public static final List<String> DEFAULT_SECTIONS = List.of("feat=Features", "fix=Fixes", "perf=Performance");

    private static final Pattern GITHUB_REPOSITORY = Pattern.compile("^(https?://[^/]+/[^/]+/[^/]+)");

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
     * <p>
     * The URL may point below the repository: Maven appends the module's path to an inherited
     * {@code <scm><url>}, and some POMs link to {@code /tree/<branch>}. On GitHub the repository is always
     * {@code owner/repo}; on GitLab, where groups nest, only {@code /-/...}, {@code /tree/...} and
     * {@code /blob/...} suffixes can be told apart from the project path.
     */
    static String commitLinkBase(String scmUrl) {
        if ( scmUrl == null || !scmUrl.strip().matches("https?://.+") ) {
            return null;
        }
        String url = scmUrl.strip().replaceFirst("[?#].*$", "").replaceFirst("/+$", "");
        String host = url.replaceFirst("https?://", "").replaceFirst("/.*", "").toLowerCase(Locale.ROOT);
        if ( host.equals("github.com") ) {
            Matcher repository = GITHUB_REPOSITORY.matcher(url);
            return repository.find() ? repository.group(1).replaceFirst("\\.git$", "") + "/commit/" : null;
        }
        if ( host.equals("gitlab.com") || host.startsWith("gitlab.") ) {
            return url.replaceFirst("/(-|tree|blob)(/.*)?$", "").replaceFirst("\\.git$", "") + "/-/commit/";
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
