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
