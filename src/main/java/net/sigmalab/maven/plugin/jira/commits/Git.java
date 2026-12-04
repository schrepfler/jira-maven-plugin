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
