package net.sigmalab.maven.plugin.jira.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.noContent;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.ServerSocket;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

class HttpJiraClientTest {

    @RegisterExtension
    static WireMockExtension jira = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private HttpJiraClient client;

    @BeforeEach
    void setUp() {
        client = new HttpJiraClient(URI.create(jira.baseUrl() + "/jira"), HttpJiraClient.basic("user", "pässword"),
                Duration.ofSeconds(5), Duration.ofSeconds(5));
    }

    private String version(int id, String name, boolean released) {
        return "{\"self\":\"" + jira.baseUrl() + "/jira/rest/api/2/version/" + id + "\",\"id\":\"" + id
                + "\",\"name\":\"" + name + "\",\"archived\":false,\"released\":" + released + "}";
    }

    @Test
    void versionsOfTheProject() {
        jira.stubFor(get(urlPathEqualTo("/jira/rest/api/latest/project/MY%20KEY")).willReturn(okJson(
                "{\"key\":\"MY KEY\",\"versions\":[" + version(1, "1.0", true) + ","
                        + "{\"id\":\"2\",\"name\":\"1.1\",\"description\":\"Next\",\"released\":false,"
                        + "\"releaseDate\":\"2026-12-24\"}]}")));

        List<JiraVersion> versions = client.versions("MY KEY");

        assertThat(versions.stream().map(JiraVersion::name).collect(Collectors.toList()), contains("1.0", "1.1"));
        assertThat(versions.get(0).id(), is(1L));
        assertThat(versions.get(0).released(), is(true));
        assertThat(versions.get(0).self(), is(URI.create(jira.baseUrl() + "/jira/rest/api/2/version/1")));
        assertThat(versions.get(1).description(), is("Next"));
        assertThat(versions.get(1).releaseDate(), is(LocalDate.of(2026, 12, 24)));
        assertThat(versions.get(1).self(), is(nullValue()));
        jira.verify(getRequestedFor(urlPathEqualTo("/jira/rest/api/latest/project/MY%20KEY"))
                .withHeader("Authorization", equalTo(HttpJiraClient.basic("user", "pässword")))
                .withHeader("Accept", equalTo("application/json")));
    }

    @Test
    void createVersion() {
        jira.stubFor(post(urlPathEqualTo("/jira/rest/api/latest/version")).willReturn(okJson(version(3, "2.0", false))));

        JiraVersion created = client.createVersion("KEY", "2.0", null, null);

        assertThat(created.id(), is(3L));
        jira.verify(postRequestedFor(urlPathEqualTo("/jira/rest/api/latest/version"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson("{\"name\":\"2.0\",\"project\":\"KEY\",\"released\":false,"
                        + "\"archived\":false}")));
    }

    @Test
    void createVersionWithStartDate() {
        jira.stubFor(post(urlPathEqualTo("/jira/rest/api/latest/version")).willReturn(okJson(version(3, "2.0", false))));

        client.createVersion("KEY", "2.0", "Next", LocalDate.of(2026, 12, 4));

        jira.verify(postRequestedFor(urlPathEqualTo("/jira/rest/api/latest/version"))
                .withRequestBody(equalToJson("{\"name\":\"2.0\",\"project\":\"KEY\",\"description\":\"Next\","
                        + "\"startDate\":\"2026-12-04\",\"released\":false,\"archived\":false}")));
    }

    @Test
    void updateVersionDescriptionSendsOnlyTheDescription() {
        jira.stubFor(put(urlPathEqualTo("/jira/rest/api/latest/version/2")).willReturn(okJson(version(2, "1.1", true))));
        // Jira's self link names another host: it must not be used.
        JiraVersion version = new JiraVersion(2L, "1.1", "Old", true, false, LocalDate.of(2026, 12, 1),
                URI.create("http://elsewhere.invalid/rest/api/2/version/2"));

        client.updateVersionDescription(version, "Line 1\nLine 2");

        // Jira leaves fields that are not in the request as they are.
        jira.verify(putRequestedFor(urlPathEqualTo("/jira/rest/api/latest/version/2"))
                .withRequestBody(equalToJson("{\"description\":\"Line 1\\nLine 2\"}")));
    }

    private static com.github.tomakehurst.wiremock.matching.StringValuePattern containing(String text) {
        return com.github.tomakehurst.wiremock.client.WireMock.containing(text);
    }

    @Test
    void releaseVersionByIdUnderTheConfiguredUrl() {
        jira.stubFor(put(urlPathEqualTo("/jira/rest/api/latest/version/2")).willReturn(okJson(version(2, "1.1", true))));
        // Jira's self link names another host (a misconfigured base URL): it must not be used.
        JiraVersion version = new JiraVersion(2L, "1.1", "Notes", false, false, null,
                URI.create("http://internal.invalid:8080/rest/api/2/version/2"));

        JiraVersion released = client.releaseVersion("KEY", version, LocalDate.of(2026, 12, 4));

        assertThat(released.released(), is(true));
        jira.verify(putRequestedFor(urlPathEqualTo("/jira/rest/api/latest/version/2")).withRequestBody(equalToJson(
                "{\"project\":\"KEY\",\"name\":\"1.1\",\"description\":\"Notes\",\"releaseDate\":\"2026-12-04\","
                        + "\"archived\":false,\"released\":true}")));
    }

    @Test
    void setFixVersions() {
        jira.stubFor(put(urlPathEqualTo("/jira/rest/api/latest/issue/KEY-1")).willReturn(noContent()));

        client.setFixVersions("KEY-1", List.of(9L, 3L));

        jira.verify(putRequestedFor(urlPathEqualTo("/jira/rest/api/latest/issue/KEY-1")).withRequestBody(
                equalToJson("{\"fields\":{\"fixVersions\":[{\"id\":\"9\"},{\"id\":\"3\"}]}}")));
    }

    /** A full Data Center issue, as /search returns it with expand=names. */
    private static final String FULL_ISSUE = "{\"expand\":\"names\",\"id\":\"10001\",\"key\":\"KEY-1\","
            + "\"fields\":{\"summary\":\"Pay by card\",\"issuetype\":{\"name\":\"Story\",\"subtask\":false},"
            + "\"status\":{\"name\":\"Done\"},\"priority\":{\"name\":\"High\"},\"resolution\":{\"name\":\"Fixed\"},"
            + "\"assignee\":{\"name\":\"jdoe\",\"displayName\":\"Jane Doe\",\"avatarUrls\":{}},"
            + "\"reporter\":{\"accountId\":\"5b1\",\"displayName\":\"Max\"},"
            + "\"components\":[{\"id\":\"1\",\"name\":\"api\"},{\"id\":\"2\",\"name\":\"ui\"}],"
            + "\"labels\":[\"pay\",\"card\"],\"fixVersions\":[{\"id\":\"2\",\"name\":\"1.1\",\"released\":false}],"
            + "\"created\":\"2026-12-01T10:00:00.000+0100\",\"updated\":\"2026-12-02T10:00:00.000+01:00\","
            + "\"duedate\":\"2026-12-24\",\"customfield_10010\":{\"value\":\"Gold\"}}}";

    /** A sparse issue, as older Jira Server versions and minimal fixtures send: no expand, names, users... */
    private static final String SPARSE_ISSUE = "{\"key\":\"KEY-2\",\"fields\":{\"summary\":\"Old\","
            + "\"priority\":null,\"assignee\":null,\"created\":\"not a date\"}}";

    @Test
    void serverSearchReadsFullAndSparseIssues() {
        jira.stubFor(get(urlPathEqualTo("/jira/rest/api/latest/search")).willReturn(okJson(
                "{\"startAt\":0,\"maxResults\":50,\"total\":7,\"names\":{\"customfield_10010\":\"Tier\"},"
                        + "\"issues\":[" + FULL_ISSUE + "," + SPARSE_ISSUE + "]}")));

        SearchPage page = client.searchServer("project = 'KEY' AND fixVersion = '1.1'", 40, 50);

        jira.verify(getRequestedFor(urlPathEqualTo("/jira/rest/api/latest/search"))
                .withQueryParam("jql", equalTo("project = 'KEY' AND fixVersion = '1.1'"))
                .withQueryParam("startAt", equalTo("40")).withQueryParam("maxResults", equalTo("50"))
                .withQueryParam("expand", equalTo("names")));
        assertThat(page.total(), is(7));
        assertThat(page.nextPageToken(), is(nullValue()));

        JiraIssue full = page.issues().get(0);
        assertThat(full.key(), is("KEY-1"));
        assertThat(full.summary(), is("Pay by card"));
        assertThat(full.type(), is("Story"));
        assertThat(full.status(), is("Done"));
        assertThat(full.priority(), is("High"));
        assertThat(full.resolution(), is("Fixed"));
        assertThat(full.assignee().display(), is("Jane Doe"));
        assertThat(full.reporter().display(), is("Max"));
        assertThat(full.components(), contains("api", "ui"));
        assertThat(full.labels(), contains("pay", "card"));
        assertThat(full.fixVersions().get(0).id(), is(2L));
        assertThat(full.created(), is(OffsetDateTime.of(2026, 12, 1, 10, 0, 0, 0, ZoneOffset.ofHours(1))));
        assertThat(full.updated(), is(OffsetDateTime.of(2026, 12, 2, 10, 0, 0, 0, ZoneOffset.ofHours(1))));
        assertThat(full.due(), is(LocalDate.of(2026, 12, 24)));
        assertThat(full.field("customfield_10010").name(), is("Tier"));
        assertThat(full.field("customfield_10010").value().path("value").stringValue(), is("Gold"));

        JiraIssue sparse = page.issues().get(1);
        assertThat(sparse.key(), is("KEY-2"));
        assertThat(sparse.type(), is(nullValue()));
        assertThat(sparse.priority(), is(nullValue()));
        assertThat(sparse.assignee(), is(nullValue()));
        assertThat(sparse.created(), is(nullValue()));
        assertThat(sparse.components(), is(empty()));
        assertThat(sparse.fixVersions(), is(empty()));
        assertThat(sparse.field("customfield_10010"), is(nullValue()));
    }

    @Test
    void cloudSearchFollowsTokens() {
        jira.stubFor(get(urlPathEqualTo("/jira/rest/api/latest/search/jql")).withQueryParam("nextPageToken", absent())
                .willReturn(okJson("{\"issues\":[" + FULL_ISSUE + "],\"nextPageToken\":\"page-2\",\"isLast\":false}")));
        jira.stubFor(get(urlPathEqualTo("/jira/rest/api/latest/search/jql"))
                .withQueryParam("nextPageToken", equalTo("page-2"))
                .willReturn(okJson("{\"issues\":[" + SPARSE_ISSUE + "],\"isLast\":true}")));

        SearchPage first = client.searchCloud("project = KEY", null, 100);
        SearchPage second = client.searchCloud("project = KEY", first.nextPageToken(), 100);

        assertThat(first.nextPageToken(), is("page-2"));
        assertThat(first.total(), is(nullValue()));
        assertThat(second.nextPageToken(), is(nullValue()));
        assertThat(second.issues().get(0).key(), is("KEY-2"));
        jira.verify(2, getRequestedFor(urlPathEqualTo("/jira/rest/api/latest/search/jql"))
                .withQueryParam("fields", equalTo("*navigable")).withQueryParam("maxResults", equalTo("100")));
    }

    @Test
    void bearerToken() {
        HttpJiraClient pat = new HttpJiraClient(URI.create(jira.baseUrl()), HttpJiraClient.bearer("pat-123"), null, null);
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY")).willReturn(okJson("{\"versions\":[]}")));

        assertThat(pat.versions("KEY"), is(empty()));
        jira.verify(getRequestedFor(urlPathEqualTo("/rest/api/latest/project/KEY"))
                .withHeader("Authorization", equalTo("Bearer pat-123")));
    }

    @Test
    void errorStatusCarriesJirasMessages() {
        jira.stubFor(post(urlPathEqualTo("/jira/rest/api/latest/version")).willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"errorMessages\":[\"Bad version\"],\"errors\":{\"name\":\"exists\"}}")));

        JiraException e = assertThrows(JiraException.class, () -> client.createVersion("KEY", "1.0", null, null));

        assertThat(e.status().getAsInt(), is(400));
        assertThat(e.getMessage(), is("Bad version; name: exists"));
    }

    @Test
    void errorStatusWithHtmlBody() {
        jira.stubFor(get(urlPathEqualTo("/jira/rest/api/latest/project/KEY")).willReturn(aResponse().withStatus(401)
                .withBody("<html>\n<body>Unauthorized</body></html>")));

        JiraException e = assertThrows(JiraException.class, () -> client.versions("KEY"));

        assertThat(e.status().getAsInt(), is(401));
        assertThat(e.getMessage(), is("<html> <body>Unauthorized</body></html>"));
    }

    @Test
    void okThatIsNotJson() {
        jira.stubFor(get(urlPathEqualTo("/jira/rest/api/latest/project/KEY")).willReturn(aResponse().withStatus(200)
                .withBody("<html>login</html>")));

        JiraException e = assertThrows(JiraException.class, () -> client.versions("KEY"));

        assertThat(e.status().isPresent(), is(false));
        assertThat(e.getMessage(), containsString("not JSON"));
    }

    @Test
    void unreachable() throws Exception {
        int port;
        try ( ServerSocket socket = new ServerSocket(0) ) {
            port = socket.getLocalPort();
        }
        HttpJiraClient down = new HttpJiraClient(URI.create("http://127.0.0.1:" + port), HttpJiraClient.basic("u", "p"),
                Duration.ofSeconds(2), Duration.ofSeconds(2));

        JiraException e = assertThrows(JiraException.class, () -> down.versions("KEY"));

        assertThat(e.status().isPresent(), is(false));
        assertThat(e.getMessage(), containsString("Could not reach Jira"));
    }

    @Test
    void versionWithoutIdUsesSelfOnlyUnderTheConfiguredUrl() {
        jira.stubFor(put(urlPathEqualTo("/jira/rest/api/2/version/7")).willReturn(okJson(version(7, "1.1", true))));
        JiraVersion sameSite = new JiraVersion(null, "1.1", null, false, false, null,
                URI.create(jira.baseUrl() + "/jira/rest/api/2/version/7"));
        assertThat(client.releaseVersion("KEY", sameSite, LocalDate.of(2026, 12, 4)).released(), is(true));

        JiraVersion elsewhere = new JiraVersion(null, "1.1", null, false, false, null,
                URI.create("http://internal.invalid:8080/rest/api/2/version/7"));
        JiraException e = org.junit.jupiter.api.Assertions.assertThrows(JiraException.class,
                () -> client.releaseVersion("KEY", elsewhere, LocalDate.of(2026, 12, 4)));
        assertThat(e.getMessage(), containsString("no id for version '1.1'"));
    }

    @Test
    void requestsGoThroughTheProxy() {
        // WireMock stands in for the proxy: a host that does not exist can only be reached through it.
        jira.stubFor(get(urlPathEqualTo("/jira/rest/api/latest/project/KEY"))
                .willReturn(okJson("{\"versions\":[" + version(1, "1.0", true) + "]}")));
        HttpJiraClient proxied = new HttpJiraClient(URI.create("http://jira.invalid/jira"),
                HttpJiraClient.basic("user", "secret"), Duration.ofSeconds(5), Duration.ofSeconds(5),
                new HttpProxy("localhost", jira.getPort(), null, null));

        assertThat(proxied.versions("KEY").get(0).name(), is("1.0"));
    }

    // --- Jira Cloud release readiness (GraphQL) ---------------------------------------------------

    private static final String CLOUD_ID = "11111111-2222-3333-4444-555555555555";
    private static final String ACTIVATION_ID = "66666666-7777-8888-9999-000000000000";

    private void cloudSite() {
        jira.stubFor(get(urlPathEqualTo("/jira/_edge/tenant_info"))
                .willReturn(okJson("{\"cloudId\":\"" + CLOUD_ID + "\"}")));
        jira.stubFor(post(urlPathEqualTo("/jira/gateway/api/graphql"))
                .withRequestBody(containing("tenantContexts"))
                .willReturn(okJson("{\"data\":{\"tenantContexts\":[{\"activationIdByProduct\":{\"active\":\""
                        + ACTIVATION_ID + "\"}}]}}")));
    }

    private static String readiness(String approvalState, String stageInfo) {
        return "{\"data\":{\"jira\":{\"versionById\":{\"releaseApprovalState\":" + approvalState
                + ( stageInfo != null ? ",\"stageInfo\":" + stageInfo : "" ) + "}}}}";
    }

    private static JiraVersion unreleased(long id) {
        return new JiraVersion(id, "1.1", null, false, false, null, null);
    }

    @Test
    void releaseReadinessAsksTheGraphQlGatewayOnTheSameSite() {
        cloudSite();
        jira.stubFor(post(urlPathEqualTo("/jira/gateway/api/graphql")).withRequestBody(containing("versionById"))
                .willReturn(okJson(readiness("{\"approvalsRequired\":true,\"hasApproval\":false,\"canRelease\":false,"
                        + "\"blockedReason\":\"Waiting for approval\"}",
                        "{\"stages\":[\"QA\",\"Staging\"],\"currentStage\":\"QA\"}"))));

        ReleaseReadiness readiness = client.releaseReadiness(unreleased(11534)).orElseThrow();

        assertThat(readiness.canRelease(), is(false));
        assertThat(readiness.approvalsRequired(), is(true));
        assertThat(readiness.hasApproval(), is(false));
        assertThat(readiness.blockedReason(), is("Waiting for approval"));
        assertThat(readiness.stages(), contains("QA", "Staging"));
        assertThat(readiness.currentStage(), is("QA"));
        jira.verify(postRequestedFor(urlPathEqualTo("/jira/gateway/api/graphql"))
                .withHeader("Authorization", equalTo(HttpJiraClient.basic("user", "pässword")))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath("$.variables.id",
                        equalTo("ari:cloud:jira:" + CLOUD_ID + ":version/activation/" + ACTIVATION_ID + "/11534"))));
    }

    @Test
    void releaseReadinessLooksUpTheSiteOnce() {
        cloudSite();
        jira.stubFor(post(urlPathEqualTo("/jira/gateway/api/graphql")).withRequestBody(containing("versionById"))
                .willReturn(okJson(readiness("{\"approvalsRequired\":false,\"hasApproval\":false,\"canRelease\":true,"
                        + "\"blockedReason\":null}", "{\"stages\":[],\"currentStage\":\"Planned\"}"))));

        client.releaseReadiness(unreleased(1));
        ReleaseReadiness readiness = client.releaseReadiness(unreleased(2)).orElseThrow();

        assertThat(readiness.canRelease(), is(true));
        assertThat(readiness.stages(), empty());
        jira.verify(1, getRequestedFor(urlPathEqualTo("/jira/_edge/tenant_info")));
        jira.verify(1, postRequestedFor(urlPathEqualTo("/jira/gateway/api/graphql")).withRequestBody(containing("tenantContexts")));
    }

    @Test
    void releaseReadinessWithoutTheExperimentalStages() {
        cloudSite();
        jira.stubFor(post(urlPathEqualTo("/jira/gateway/api/graphql")).withRequestBody(containing("stageInfo"))
                .willReturn(okJson("{\"data\":null,\"errors\":[{\"message\":\"A field 'JiraVersion.stageInfo' in your "
                        + "query is marked as EXPERIMENTAL\"}]}")));
        jira.stubFor(post(urlPathEqualTo("/jira/gateway/api/graphql")).atPriority(10)
                .withRequestBody(containing("versionById"))
                .willReturn(okJson(readiness("{\"approvalsRequired\":true,\"hasApproval\":true,\"canRelease\":true}", null))));

        ReleaseReadiness readiness = client.releaseReadiness(unreleased(3)).orElseThrow();

        assertThat(readiness.canRelease(), is(true));
        assertThat(readiness.stages(), empty());
        assertThat(readiness.currentStage(), is(nullValue()));
    }

    @Test
    void releaseReadinessOnJiraServerFails() {
        // Jira Server / Data Center has no tenant_info: the caller treats the failure as "nothing to check".
        jira.stubFor(get(urlPathEqualTo("/jira/_edge/tenant_info")).willReturn(aResponse().withStatus(404)));

        assertThrows(JiraException.class, () -> client.releaseReadiness(unreleased(4)));
        jira.verify(0, postRequestedFor(urlPathEqualTo("/jira/gateway/api/graphql")));
    }

    @Test
    void releaseReadinessReportsGraphQlErrors() {
        cloudSite();
        jira.stubFor(post(urlPathEqualTo("/jira/gateway/api/graphql")).withRequestBody(containing("versionById"))
                .willReturn(okJson("{\"data\":{\"jira\":{\"versionById\":null}},\"errors\":[{\"message\":\"INVALID_ARI\"}]}")));

        JiraException e = assertThrows(JiraException.class, () -> client.releaseReadiness(unreleased(5)));

        assertThat(e.getMessage(), containsString("INVALID_ARI"));
    }

    @Test
    void releaseReadinessOfAVersionWithoutIdIsUnknown() {
        assertThat(client.releaseReadiness(new JiraVersion(null, "1.1", null, false, false, null, null)).isPresent(),
                is(false));
        jira.verify(0, getRequestedFor(urlPathEqualTo("/jira/_edge/tenant_info")));
    }
}
