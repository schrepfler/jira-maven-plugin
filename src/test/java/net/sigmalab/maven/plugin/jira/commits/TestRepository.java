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
