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
