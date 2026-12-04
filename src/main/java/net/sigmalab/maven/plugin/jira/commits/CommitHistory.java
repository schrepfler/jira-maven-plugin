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
