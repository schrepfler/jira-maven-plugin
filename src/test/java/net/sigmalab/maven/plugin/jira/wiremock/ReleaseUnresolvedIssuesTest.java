package net.sigmalab.maven.plugin.jira.wiremock;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.noContent;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.stream.Collectors;

import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import net.sigmalab.maven.plugin.jira.ReleaseVersionMojo;

/** release-jira-version and the unresolved issues of the version it releases (#9). */
class ReleaseUnresolvedIssuesTest {

    @RegisterExtension
    static WireMockExtension jira = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String UNRESOLVED_JQL = "project = \"KEY\" AND fixVersion = 2 AND resolution IS EMPTY";

    private String base;

    @BeforeEach
    void setUp() {
        base = jira.baseUrl();
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY")).willReturn(okJson(project(
                version(9, "other", false), version(1, "1.0", true), version(2, "1.1", false),
                version(4, "2.0", true), version(3, "1.2", false)))));
        jira.stubFor(put(urlPathEqualTo("/rest/api/latest/version/2")).willReturn(okJson(version(2, "1.1", true))));
        jira.stubFor(put(urlPathMatching("/rest/api/latest/issue/KEY-\\d+")).willReturn(noContent()));
    }

    private String version(int id, String name, boolean released) {
        return "{\"self\":\"" + base + "/rest/api/2/version/" + id + "\",\"id\":\"" + id + "\",\"name\":\"" + name
                + "\",\"description\":\"\",\"archived\":false,\"released\":" + released + ",\"projectId\":10000}";
    }

    private String project(String... versions) {
        return "{\"self\":\"" + base + "/rest/api/2/project/10000\",\"id\":\"10000\",\"key\":\"KEY\",\"name\":\"Key\","
                + "\"description\":\"\",\"lead\":{\"self\":\"" + base + "/rest/api/2/user?username=lead\","
                + "\"name\":\"lead\",\"displayName\":\"Lead\"},\"url\":\"\",\"versions\":[" + String.join(",", versions)
                + "],\"components\":[],\"issueTypes\":[],\"roles\":{}}";
    }

    /** An open issue with the given fix versions (version ids). */
    private String issue(int n, int... fixVersions) {
        String api = base + "/rest/api/2";
        String versions = Arrays.stream(fixVersions).mapToObj(id -> version(id, id == 2 ? "1.1" : "other", false))
                .collect(Collectors.joining(","));
        return "{\"id\":\"" + (10000 + n) + "\",\"key\":\"KEY-" + n + "\",\"self\":\"" + api + "/issue/" + (10000 + n)
                + "\",\"expand\":\"\",\"fields\":{\"summary\":\"Issue " + n + "\","
                + "\"issuetype\":{\"self\":\"" + api + "/issuetype/1\",\"id\":\"1\",\"name\":\"Bug\",\"subtask\":false,"
                + "\"description\":\"\",\"iconUrl\":\"" + api + "/i.png\"},"
                + "\"status\":{\"self\":\"" + api + "/status/1\",\"id\":\"1\",\"name\":\"Open\",\"description\":\"\","
                + "\"iconUrl\":\"" + api + "/s.png\"},"
                + "\"project\":{\"self\":\"" + api + "/project/10000\",\"id\":\"10000\",\"key\":\"KEY\",\"name\":\"Key\"},"
                + "\"created\":\"2026-12-01T10:00:00.000+0000\",\"updated\":\"2026-12-02T10:00:00.000+0000\","
                + "\"labels\":[],\"fixVersions\":[" + versions + "],\"versions\":[],\"components\":[],"
                + "\"issuelinks\":[],\"subtasks\":[],\"attachment\":[],\"comment\":{\"comments\":[]},"
                + "\"worklog\":{\"worklogs\":[]},\"watches\":{\"self\":\"" + api + "/w\",\"watchCount\":0,\"isWatching\":false},"
                + "\"votes\":{\"self\":\"" + api + "/v\",\"votes\":0,\"hasVoted\":false}}}";
    }

    private void unresolved(String... issues) {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search")).withQueryParam("jql", equalTo(UNRESOLVED_JQL))
                .willReturn(okJson("{\"startAt\":0,\"maxResults\":100,\"total\":" + issues.length
                        + ",\"names\":{},\"schema\":{},\"issues\":[" + String.join(",", issues) + "]}")));
    }

    private ReleaseVersionMojo mojo(String mode) {
        ReleaseVersionMojo mojo = new ReleaseVersionMojo();
        mojo.setJiraURL(base);
        mojo.setJiraProjectKey("KEY");
        mojo.setJiraUser("user");
        mojo.setJiraPassword("secret");
        mojo.setReleaseVersion("1.1-SNAPSHOT");
        if ( mode != null ) {
            mojo.setUnresolvedIssues(mode);
        }
        return mojo;
    }

    private void verifyReleased(int times) {
        jira.verify(times, putRequestedFor(urlPathEqualTo("/rest/api/latest/version/2"))
                .withRequestBody(matchingJsonPath("$.released", equalTo("true"))));
    }

    @Test
    void warnsByDefaultAndReleases() throws Exception {
        unresolved(issue(1, 2), issue(2, 2));

        mojo(null).execute();

        jira.verify(getRequestedFor(urlPathEqualTo("/rest/api/latest/search")).withQueryParam("jql", equalTo(UNRESOLVED_JQL)));
        jira.verify(0, putRequestedFor(urlPathMatching("/rest/api/latest/issue/.*")));
        verifyReleased(1);
    }

    @Test
    void failLeavesTheVersionUnreleased() {
        unresolved(issue(1, 2), issue(2, 2));

        MojoFailureException e = assertThrows(MojoFailureException.class, () -> mojo("fail").execute());

        assertThat(e.getMessage(), containsString("2 unresolved issue(s): KEY-1, KEY-2"));
        verifyReleased(0);
    }

    @Test
    void failWithoutUnresolvedIssuesReleases() throws Exception {
        unresolved();

        mojo("fail").execute();

        verifyReleased(1);
    }

    @Test
    void moveToTheNextUnreleasedVersion() throws Exception {
        unresolved(issue(1, 2, 9), issue(2, 2));

        mojo("move").execute();

        // 1.1 (id 2) is replaced by the next unreleased version after it, 1.2 (id 3): 2.0 is released, and "other"
        // (id 9) comes before 1.1. KEY-1 keeps its other fix version.
        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/issue/KEY-1")).withRequestBody(
                equalToJson("{\"fields\":{\"fixVersions\":[{\"id\":\"9\"},{\"id\":\"3\"}]}}", true, true)));
        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/issue/KEY-2")).withRequestBody(
                equalToJson("{\"fields\":{\"fixVersions\":[{\"id\":\"3\"}]}}", true, true)));
        verifyReleased(1);
    }

    @Test
    void moveToANamedVersion() throws Exception {
        unresolved(issue(1, 2));
        ReleaseVersionMojo mojo = mojo("move");
        mojo.setMoveUnresolvedTo("other");

        mojo.execute();

        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/issue/KEY-1")).withRequestBody(
                equalToJson("{\"fields\":{\"fixVersions\":[{\"id\":\"9\"}]}}", true, true)));
        verifyReleased(1);
    }

    @Test
    void moveToAReleasedVersionFails() {
        unresolved(issue(1, 2));
        ReleaseVersionMojo mojo = mojo("move");
        mojo.setMoveUnresolvedTo("2.0");

        MojoFailureException e = assertThrows(MojoFailureException.class, mojo::execute);

        assertThat(e.getMessage(), containsString("to '2.0': it is already released"));
        jira.verify(0, putRequestedFor(urlPathMatching("/rest/api/latest/issue/.*")));
        verifyReleased(0);
    }

    @Test
    void moveWithoutANextVersionFails() {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY"))
                .willReturn(okJson(project(version(1, "1.0", true), version(2, "1.1", false)))));
        unresolved(issue(1, 2));

        MojoFailureException e = assertThrows(MojoFailureException.class, () -> mojo("move").execute());

        assertThat(e.getMessage(), containsString("no unreleased version after 1.1"));
        verifyReleased(0);
    }

    @Test
    void removeTakesTheVersionOffTheIssues() throws Exception {
        unresolved(issue(1, 2, 9), issue(2, 2));

        mojo("remove").execute();

        // KEY-1 keeps its other fix version; KEY-2 is left without one.
        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/issue/KEY-1")).withRequestBody(
                equalToJson("{\"fields\":{\"fixVersions\":[{\"id\":\"9\"}]}}")));
        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/issue/KEY-2")).withRequestBody(
                equalToJson("{\"fields\":{\"fixVersions\":[]}}")));
        verifyReleased(1);
    }

    @Test
    void removeIgnoresMoveUnresolvedTo() throws Exception {
        unresolved(issue(1, 2));
        ReleaseVersionMojo mojo = mojo("REMOVE");
        mojo.setMoveUnresolvedTo("2.0");

        mojo.execute();

        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/issue/KEY-1")).withRequestBody(
                equalToJson("{\"fields\":{\"fixVersions\":[]}}")));
        verifyReleased(1);
    }

        @Test
    void ignoreDoesNotSearch() throws Exception {
        mojo("ignore").execute();

        jira.verify(0, getRequestedFor(urlPathEqualTo("/rest/api/latest/search")));
        verifyReleased(1);
    }

    @Test
    void warnStillReleasesWhenTheSearchFails() throws Exception {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search")).willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"errorMessages\":[\"no permission\"],\"errors\":{}}")));

        mojo(null).execute();

        verifyReleased(1);
    }

    @Test
    void unknownModeFailsBeforeJira() {
        MojoFailureException e = assertThrows(MojoFailureException.class, () -> mojo("delete").execute());

        assertThat(e.getMessage(), containsString("unresolvedIssues"));
        jira.verify(0, anyRequestedFor(anyUrl()));
    }
}
