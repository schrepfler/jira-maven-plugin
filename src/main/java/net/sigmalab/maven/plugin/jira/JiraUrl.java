package net.sigmalab.maven.plugin.jira;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Interprets the {@code jiraURL} parameter, which may be the site root or a link to the project:
 * <ul>
 * <li>{@code https://jira.example.com} or {@code https://example.com/jira} (site root, optionally with a context path);</li>
 * <li>{@code <root>/browse/KEY};</li>
 * <li>{@code <root>/projects/KEY/...} (Jira 7+ Server / Data Center project pages);</li>
 * <li>{@code <root>/jira/software/projects/KEY/...}, {@code <root>/jira/software/c/projects/KEY/...},
 * {@code <root>/jira/core/projects/KEY/...}, {@code <root>/jira/servicedesk/projects/KEY/...} (Jira Cloud).</li>
 * </ul>
 */
public final class JiraUrl {

    private static final Pattern PROJECT_URL = Pattern.compile(
            "^(.*?)/(?:browse|projects|jira/software(?:/c)?/projects|jira/(?:core|business|servicedesk)/projects)"
                    + "/([A-Za-z][A-Za-z0-9_]*)(?:[/?#].*)?$");

    private final String root;
    private final String projectKey;

    private JiraUrl(String root, String projectKey) {
        this.root = root;
        this.projectKey = projectKey;
    }

    public static JiraUrl parse(String url) {
        String trimmed = url.trim();
        Matcher matcher = PROJECT_URL.matcher(trimmed);
        if ( matcher.matches() ) {
            return new JiraUrl(stripTrailingSlashes(matcher.group(1)), matcher.group(2));
        }
        String withoutQuery = trimmed.replaceFirst("[?#].*$", "");
        return new JiraUrl(stripTrailingSlashes(withoutQuery), null);
    }

    private static String stripTrailingSlashes(String url) {
        return url.replaceFirst("/+$", "");
    }

    /** The Jira site root, without a trailing slash, e.g. {@code https://example.com/jira}. */
    public String root() {
        return root;
    }

    /** The project key in the URL, if it links to a project. */
    public Optional<String> projectKey() {
        return Optional.ofNullable(projectKey);
    }

    /** The browser link to an issue. */
    public String issueUrl(String issueKey) {
        return root + "/browse/" + issueKey;
    }
}
