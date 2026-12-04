package net.sigmalab.maven.plugin.jira.wiremock;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import net.sigmalab.maven.plugin.jira.AbstractJiraMojo;
import net.sigmalab.maven.plugin.jira.CreateNewVersionMojo;
import net.sigmalab.maven.plugin.jira.GenerateReleaseNotesMojo;
import net.sigmalab.maven.plugin.jira.ReleaseVersionMojo;

/**
 * Runs the goals with the real Atlassian REST client against a Jira simulated over HTTP by WireMock: request
 * paths, query parameters, authentication headers and response parsing are all exercised, unlike the mocked
 * client in the other tests.
 */
class JiraOverHttpTest {

    @RegisterExtension
    static WireMockExtension jira = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @TempDir
    Path tempDir;

    private String base;

    @BeforeEach
    void setUp() {
        base = jira.baseUrl();
    }

    // --- fixtures ----------------------------------------------------------------------------------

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

    private String issue(int n) {
        String api = base + "/rest/api/2";
        return "{\"id\":\"" + (10000 + n) + "\",\"key\":\"KEY-" + n + "\",\"self\":\"" + api + "/issue/" + (10000 + n)
                + "\",\"expand\":\"\",\"fields\":{\"summary\":\"Issue " + n + "\","
                + "\"issuetype\":{\"self\":\"" + api + "/issuetype/1\",\"id\":\"1\",\"name\":\"Bug\",\"subtask\":false,"
                + "\"description\":\"\",\"iconUrl\":\"" + api + "/i.png\"},"
                + "\"status\":{\"self\":\"" + api + "/status/1\",\"id\":\"1\",\"name\":\"Done\",\"description\":\"\","
                + "\"iconUrl\":\"" + api + "/s.png\"},"
                + "\"project\":{\"self\":\"" + api + "/project/10000\",\"id\":\"10000\",\"key\":\"KEY\",\"name\":\"Key\"},"
                + "\"created\":\"2026-12-01T10:00:00.000+0000\",\"updated\":\"2026-12-02T10:00:00.000+0000\","
                + "\"labels\":[],\"fixVersions\":[],\"versions\":[],\"components\":[],\"issuelinks\":[],\"subtasks\":[],"
                + "\"attachment\":[],\"comment\":{\"comments\":[]},"
                + "\"worklog\":{\"worklogs\":[]},\"watches\":{\"self\":\"" + api + "/w\",\"watchCount\":0,\"isWatching\":false},"
                + "\"votes\":{\"self\":\"" + api + "/v\",\"votes\":0,\"hasVoted\":false}}}";
    }

    private String issues(int from, int to) {
        return IntStream.rangeClosed(from, to).mapToObj(this::issue).collect(Collectors.joining(","));
    }

    private static <T extends AbstractJiraMojo> T connect(T mojo) {
        mojo.setJiraProjectKey("KEY");
        mojo.setJiraUser("user");
        mojo.setJiraPassword("secret");
        return mojo;
    }

    private <T extends AbstractJiraMojo> T connectWithToken(T mojo) {
        mojo.setJiraProjectKey("KEY");
        mojo.setJiraPersonalAccessToken("pat-123");
        return mojo;
    }

    private static String basic(String user, String password) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    // --- create-new-jira-version ---------------------------------------------------------------------

    @Test
    void createsTheDevelopmentVersion() throws Exception {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY")).willReturn(okJson(project(version(1, "1.0", true)))));
        jira.stubFor(post(urlPathEqualTo("/rest/api/latest/version")).willReturn(okJson(version(2, "1.1", false))));

        CreateNewVersionMojo mojo = connect(new CreateNewVersionMojo());
        mojo.setJiraURL(base + "/browse/KEY");
        mojo.setDevelopmentVersion("1.1-SNAPSHOT");
        mojo.execute();

        jira.verify(postRequestedFor(urlPathEqualTo("/rest/api/latest/version"))
                .withHeader("Authorization", equalTo(basic("user", "secret")))
                .withRequestBody(matchingJsonPath("$.name", equalTo("1.1")))
                .withRequestBody(matchingJsonPath("$.project", equalTo("KEY"))));
    }

    @Test
    void doesNotCreateAnExistingVersion() throws Exception {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY")).willReturn(okJson(project(version(2, "1.1", false)))));

        CreateNewVersionMojo mojo = connect(new CreateNewVersionMojo());
        mojo.setJiraURL(base);
        mojo.setDevelopmentVersion("1.1-SNAPSHOT");
        mojo.execute();

        jira.verify(0, postRequestedFor(urlPathEqualTo("/rest/api/latest/version")));
    }

    @Test
    void tokenWithoutUsernameIsSentAsBearer() throws Exception {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY")).willReturn(okJson(project(version(2, "1.1", false)))));

        CreateNewVersionMojo mojo = connectWithToken(new CreateNewVersionMojo());
        mojo.setJiraURL(base);
        mojo.setDevelopmentVersion("1.1");
        mojo.execute();

        jira.verify(getRequestedFor(urlPathEqualTo("/rest/api/latest/project/KEY"))
                .withHeader("Authorization", equalTo("Bearer pat-123")));
    }

    @Test
    void unauthorizedFailsTheBuild() {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY")).willReturn(aResponse().withStatus(401)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"errorMessages\":[\"You are not authenticated.\"],\"errors\":{}}")));

        CreateNewVersionMojo mojo = connect(new CreateNewVersionMojo());
        mojo.setJiraURL(base);
        mojo.setDevelopmentVersion("1.1");

        MojoExecutionException e = assertThrows(MojoExecutionException.class, mojo::execute);
        assertThat(e.getMessage(), containsString("HTTP 401"));
    }

    // --- release-jira-version ------------------------------------------------------------------------

    @Test
    void releasesTheVersion() throws Exception {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY"))
                .willReturn(okJson(project(version(1, "1.0", true), version(2, "1.1", false)))));
        jira.stubFor(put(urlPathEqualTo("/rest/api/latest/version/2")).willReturn(okJson(version(2, "1.1", true))));

        ReleaseVersionMojo mojo = connect(new ReleaseVersionMojo());
        mojo.setJiraURL(base);
        mojo.setReleaseVersion("1.1-SNAPSHOT");
        mojo.execute();

        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/version/2"))
                .withRequestBody(matchingJsonPath("$.released", equalTo("true")))
                .withRequestBody(matchingJsonPath("$.releaseDate", matching("\\d{4}-\\d{2}-\\d{2}"))));
    }

    @Test
    void releasingAnUnknownVersionFails() {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY")).willReturn(okJson(project(version(1, "1.0", true)))));

        ReleaseVersionMojo mojo = connect(new ReleaseVersionMojo());
        mojo.setJiraURL(base);
        mojo.setReleaseVersion("9.9");

        assertThrows(MojoFailureException.class, mojo::execute);
        jira.verify(0, putRequestedFor(urlPathEqualTo("/rest/api/latest/version/2")));
    }

    // --- release-jira-version: Jira Cloud approvals --------------------------------------------------

    private void cloudReleaseState(boolean canRelease) {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY"))
                .willReturn(okJson(project(version(1, "1.0", true), version(2, "1.1", false)))));
        jira.stubFor(put(urlPathEqualTo("/rest/api/latest/version/2")).willReturn(okJson(version(2, "1.1", true))));
        jira.stubFor(get(urlPathEqualTo("/_edge/tenant_info")).willReturn(okJson("{\"cloudId\":\"c-1\"}")));
        jira.stubFor(post(urlPathEqualTo("/gateway/api/graphql")).withRequestBody(containing("tenantContexts"))
                .willReturn(okJson("{\"data\":{\"tenantContexts\":[{\"activationIdByProduct\":{\"active\":\"a-1\"}}]}}")));
        jira.stubFor(post(urlPathEqualTo("/gateway/api/graphql")).withRequestBody(containing("versionById"))
                .willReturn(okJson("{\"data\":{\"jira\":{\"versionById\":{\"releaseApprovalState\":{"
                        + "\"approvalsRequired\":true,\"hasApproval\":" + canRelease + ",\"canRelease\":" + canRelease
                        + ",\"blockedReason\":" + ( canRelease ? "null" : "\"Waiting for 2 approvals\"" ) + "},"
                        + "\"stageInfo\":{\"stages\":[],\"currentStage\":\"Planned\"}}}}}")));
    }

    private ReleaseVersionMojo releaseOnCloud() {
        ReleaseVersionMojo mojo = connect(new ReleaseVersionMojo());
        mojo.setJiraURL(base);
        mojo.setJiraDeployment("cloud");
        mojo.setUnresolvedIssues("ignore");
        mojo.setReleaseVersion("1.1-SNAPSHOT");
        return mojo;
    }

    @Test
    void anApprovedVersionIsReleased() throws Exception {
        cloudReleaseState(true);

        releaseOnCloud().execute();

        jira.verify(postRequestedFor(urlPathEqualTo("/gateway/api/graphql")).withRequestBody(containing("versionById")));
        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/version/2")));
    }

    @Test
    void aVersionWaitingForApprovalStaysUnreleasedByDefault() throws Exception {
        cloudReleaseState(false);

        releaseOnCloud().execute();

        jira.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void aVersionWaitingForApprovalCanFailTheBuild() {
        cloudReleaseState(false);
        ReleaseVersionMojo mojo = releaseOnCloud();
        mojo.setPendingApprovals("fail");

        MojoFailureException e = assertThrows(MojoFailureException.class, mojo::execute);

        assertThat(e.getMessage(), containsString("Waiting for 2 approvals"));
        jira.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void ignoringApprovalsDoesNotAskJira() throws Exception {
        cloudReleaseState(false);
        ReleaseVersionMojo mojo = releaseOnCloud();
        mojo.setPendingApprovals("ignore");

        mojo.execute();

        jira.verify(0, getRequestedFor(urlPathEqualTo("/_edge/tenant_info")));
        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/version/2")));
    }

    @Test
    void jiraServerIsNotAskedAboutApprovals() throws Exception {
        cloudReleaseState(false);
        ReleaseVersionMojo mojo = releaseOnCloud();
        mojo.setJiraDeployment("server");

        mojo.execute();

        jira.verify(0, getRequestedFor(urlPathEqualTo("/_edge/tenant_info")));
        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/version/2")));
    }

    @Test
    void whenJiraCloudCannotBeAskedTheVersionIsReleased() throws Exception {
        cloudReleaseState(false);
        jira.stubFor(post(urlPathEqualTo("/gateway/api/graphql")).atPriority(1)
                .willReturn(aResponse().withStatus(403).withBody("{\"errorMessages\":[\"Forbidden\"]}")));

        releaseOnCloud().execute();

        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/version/2")));
    }

    @Test
    void anUnknownPendingApprovalsValueFailsBeforeJiraIsContacted() {
        ReleaseVersionMojo mojo = releaseOnCloud();
        mojo.setPendingApprovals("later");

        MojoFailureException e = assertThrows(MojoFailureException.class, mojo::execute);

        assertThat(e.getMessage(), containsString("wait, fail or ignore"));
        jira.verify(0, getRequestedFor(anyUrl()));
    }

    // --- generate-release-notes ----------------------------------------------------------------------

    private GenerateReleaseNotesMojo releaseNotes(File target) {
        GenerateReleaseNotesMojo mojo = connect(new GenerateReleaseNotesMojo());
        mojo.setReleaseVersion("1.1");
        mojo.setJqlTemplate("project = ''{0}'' AND fixVersion = ''{1}''");
        mojo.setFormat("MarkDownGenerator");
        mojo.setTargetFile(target);
        return mojo;
    }

    private static List<String> issueRows(File notes) throws Exception {
        return Files.readAllLines(notes.toPath()).stream().filter(l -> l.startsWith("| [KEY-")).collect(Collectors.toList());
    }

    @Test
    void serverSearchPagesWithStartAt() throws Exception {
        // Jira caps pages below the requested size: 40 issues per page here, 90 in all.
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search")).withQueryParam("startAt", equalTo("0"))
                .willReturn(okJson("{\"startAt\":0,\"maxResults\":40,\"total\":90,\"issues\":[" + issues(1, 40) + "],\"names\":{},\"schema\":{}}")));
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search")).withQueryParam("startAt", equalTo("40"))
                .willReturn(okJson("{\"startAt\":40,\"maxResults\":40,\"total\":90,\"issues\":[" + issues(41, 80) + "],\"names\":{},\"schema\":{}}")));
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search")).withQueryParam("startAt", equalTo("80"))
                .willReturn(okJson("{\"startAt\":80,\"maxResults\":40,\"total\":90,\"issues\":[" + issues(81, 90) + "],\"names\":{},\"schema\":{}}")));

        File notes = tempDir.resolve("out/notes.md").toFile();
        GenerateReleaseNotesMojo mojo = releaseNotes(notes);
        mojo.setJiraURL(base + "/projects/KEY/summary");
        mojo.execute();

        List<String> rows = issueRows(notes);
        assertThat(rows, hasSize(90));
        assertThat(rows.get(0), containsString("[KEY-1](" + base + "/browse/KEY-1)"));
        jira.verify(getRequestedFor(urlPathEqualTo("/rest/api/latest/search"))
                .withQueryParam("jql", equalTo("project = 'KEY' AND fixVersion = '1.1'")));
    }

    @Test
    void cloudSearchFollowsPageTokensAndAsksForFields() throws Exception {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search/jql")).withQueryParam("nextPageToken", absent())
                .willReturn(okJson("{\"issues\":[" + issues(1, 50) + "],\"names\":{},\"schema\":{},\"nextPageToken\":\"page-2\"}")));
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search/jql")).withQueryParam("nextPageToken", equalTo("page-2"))
                .willReturn(okJson("{\"issues\":[" + issues(51, 60) + "],\"names\":{},\"schema\":{}}")));

        File notes = tempDir.resolve("notes.md").toFile();
        GenerateReleaseNotesMojo mojo = releaseNotes(notes);
        mojo.setJiraURL(base);
        mojo.setJiraDeployment("cloud");
        mojo.execute();

        assertThat(issueRows(notes), hasSize(60));
        jira.verify(2, getRequestedFor(urlPathEqualTo("/rest/api/latest/search/jql"))
                .withQueryParam("fields", equalTo("*navigable")));
        jira.verify(0, getRequestedFor(urlPathEqualTo("/rest/api/latest/search")));
    }

    private void classicSearchRemoved() {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search")).willReturn(aResponse().withStatus(410)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"errorMessages\":[\"The requested API has been removed. Please migrate to the "
                        + "/rest/api/3/search/jql API.\"],\"errors\":{}}")));
    }

    @Test
    void cloudOnACustomDomainFallsBackToCloudSearch() throws Exception {
        classicSearchRemoved();
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search/jql")).willReturn(okJson(
                "{\"issues\":[{\"key\":\"KEY-1\",\"fields\":{\"summary\":\"Found on Cloud\"}}],\"isLast\":true}")));

        File notes = tempDir.resolve("notes.md").toFile();
        GenerateReleaseNotesMojo mojo = releaseNotes(notes);
        mojo.setJiraURL(base);
        mojo.execute();

        assertThat(issueRows(notes), hasSize(1));
        jira.verify(getRequestedFor(urlPathEqualTo("/rest/api/latest/search/jql")));
    }

    @Test
    void removedClassicSearchWithServerDeploymentSuggestsCloud() {
        classicSearchRemoved();

        GenerateReleaseNotesMojo mojo = releaseNotes(tempDir.resolve("notes.md").toFile());
        mojo.setJiraURL(base);
        mojo.setJiraDeployment("server");

        Exception e = assertThrows(Exception.class, mojo::execute);
        assertThat(e.getMessage(), containsString("<jiraDeployment>cloud</jiraDeployment>"));
    }

    @Test
    void emptySearchWritesNotesWithoutIssues() throws Exception {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search"))
                .willReturn(okJson("{\"startAt\":0,\"maxResults\":100,\"total\":0,\"issues\":[]}")));

        File notes = tempDir.resolve("notes.md").toFile();
        GenerateReleaseNotesMojo mojo = releaseNotes(notes);
        mojo.setJiraURL(base);
        mojo.setUpdateVersionDescription(false);
        mojo.execute();

        assertThat(notes.exists(), is(true));
        assertThat(issueRows(notes), hasSize(0));
        // Turned off: the version is not looked up or changed.
        jira.verify(0, getRequestedFor(urlPathEqualTo("/rest/api/latest/project/KEY")));
        jira.verify(0, putRequestedFor(anyUrl()));
    }

    // --- release notes in the version description -------------------------------------------------

    private void searchFinds(int issues) {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search")).willReturn(okJson("{\"startAt\":0,\"maxResults\":"
                + issues + ",\"total\":" + issues + ",\"issues\":[" + issues(1, issues) + "]}")));
    }

    private String version(int id, String name, boolean released, String description) {
        return version(id, name, released).replace("\"description\":\"\"", "\"description\":\"" + json(description) + "\"");
    }

    private static String json(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n");
    }

    private GenerateReleaseNotesMojo releaseNotesIntoDescription(File target) {
        // On by default.
        GenerateReleaseNotesMojo mojo = releaseNotes(target);
        mojo.setJiraURL(base);
        mojo.setReleaseVersion("1.1-SNAPSHOT");
        return mojo;
    }

    @Test
    void writesTheNotesIntoTheVersionDescription() throws Exception {
        searchFinds(3);
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY"))
                .willReturn(okJson(project(version(1, "1.0", true), version(2, "1.1", false, "Old text")))));
        jira.stubFor(put(urlPathEqualTo("/rest/api/latest/version/2")).willReturn(okJson(version(2, "1.1", false))));

        File notes = tempDir.resolve("notes.md").toFile();
        releaseNotesIntoDescription(notes).execute();

        String written = Files.readString(notes.toPath());
        assertThat(written, containsString("[KEY-3]"));
        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/version/2"))
                .withHeader("Authorization", equalTo(basic("user", "secret")))
                .withRequestBody(equalToJson("{\"description\":\"" + json(written) + "\"}")));
    }

    @Test
    void anUnchangedDescriptionIsNotSentAgain() throws Exception {
        searchFinds(3);
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY"))
                .willReturn(okJson(project(version(2, "1.1", false)))));
        jira.stubFor(put(urlPathEqualTo("/rest/api/latest/version/2")).willReturn(okJson(version(2, "1.1", false))));
        File notes = tempDir.resolve("notes.md").toFile();
        releaseNotesIntoDescription(notes).execute();
        String written = Files.readString(notes.toPath());

        // Re-run: Jira now holds the notes.
        jira.resetRequests();
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY"))
                .willReturn(okJson(project(version(2, "1.1", false, written)))));
        releaseNotesIntoDescription(notes).execute();

        jira.verify(getRequestedFor(urlPathEqualTo("/rest/api/latest/project/KEY")));
        jira.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void notesLongerThanJiraAllowsAreCutAtALine() throws Exception {
        searchFinds(400);
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY"))
                .willReturn(okJson(project(version(2, "1.1", false)))));
        jira.stubFor(put(urlPathEqualTo("/rest/api/latest/version/2")).willReturn(okJson(version(2, "1.1", false))));

        File notes = tempDir.resolve("notes.md").toFile();
        releaseNotesIntoDescription(notes).execute();

        assertThat(issueRows(notes), hasSize(400));
        String sent = jira.findAll(putRequestedFor(urlPathEqualTo("/rest/api/latest/version/2"))).get(0).getBodyAsString();
        String description = tools.jackson.databind.json.JsonMapper.builder().build().readTree(sent).path("description").asString();
        assertThat(description.getBytes(StandardCharsets.UTF_8).length <= 16384, is(true));
        assertThat(description, endsWith("(truncated: the release notes are longer than Jira allows)"));
        assertThat(Files.readString(notes.toPath()), startsWith(description.substring(0, description.lastIndexOf('\n'))));
    }

    @Test
    void anUnknownVersionOnlyWarns() throws Exception {
        searchFinds(1);
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY")).willReturn(okJson(project(version(1, "1.0", true)))));

        File notes = tempDir.resolve("notes.md").toFile();
        releaseNotesIntoDescription(notes).execute();

        assertThat(notes.exists(), is(true));
        jira.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void noPermissionToEditTheVersionOnlyWarns() throws Exception {
        searchFinds(1);
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY")).willReturn(okJson(project(version(2, "1.1", false)))));
        jira.stubFor(put(urlPathEqualTo("/rest/api/latest/version/2")).willReturn(aResponse().withStatus(403)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"errorMessages\":[\"You do not have permission to edit versions.\"],\"errors\":{}}")));

        File notes = tempDir.resolve("notes.md").toFile();
        releaseNotesIntoDescription(notes).execute();

        assertThat(issueRows(notes), hasSize(1));
        jira.verify(putRequestedFor(urlPathEqualTo("/rest/api/latest/version/2")));
    }

    // --- start date ---------------------------------------------------------------------------------

    @Test
    void createsTheVersionWithTodayAsStartDate() throws Exception {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY")).willReturn(okJson(project())));
        jira.stubFor(post(urlPathEqualTo("/rest/api/latest/version")).willReturn(okJson(version(3, "2.0", false))));

        CreateNewVersionMojo mojo = connect(new CreateNewVersionMojo());
        mojo.setJiraURL(base);
        mojo.setDevelopmentVersion("2.0-SNAPSHOT");
        mojo.execute();

        jira.verify(postRequestedFor(urlPathEqualTo("/rest/api/latest/version"))
                .withRequestBody(matchingJsonPath("$.startDate", equalTo(java.time.LocalDate.now().toString()))));
    }

    @Test
    void anOlderJiraRefusingTheStartDateGetsTheVersionWithoutOne() throws Exception {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY")).willReturn(okJson(project())));
        jira.stubFor(post(urlPathEqualTo("/rest/api/latest/version")).atPriority(1)
                .withRequestBody(matchingJsonPath("$.startDate"))
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                        .withBody("{\"errorMessages\":[\"Unrecognized field \\\"startDate\\\"\"],\"errors\":{}}")));
        jira.stubFor(post(urlPathEqualTo("/rest/api/latest/version")).atPriority(2)
                .willReturn(okJson(version(3, "2.0", false))));

        CreateNewVersionMojo mojo = connect(new CreateNewVersionMojo());
        mojo.setJiraURL(base);
        mojo.setDevelopmentVersion("2.0-SNAPSHOT");
        mojo.execute();

        jira.verify(2, postRequestedFor(urlPathEqualTo("/rest/api/latest/version")));
        jira.verify(postRequestedFor(urlPathEqualTo("/rest/api/latest/version"))
                .withRequestBody(equalToJson("{\"name\":\"2.0\",\"project\":\"KEY\",\"released\":false,\"archived\":false}")));
    }

    @Test
    void versionPayloadIsValidJson() throws Exception {
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/project/KEY")).willReturn(okJson(project())));
        jira.stubFor(post(urlPathEqualTo("/rest/api/latest/version")).willReturn(okJson(version(3, "2.0", false))));

        CreateNewVersionMojo mojo = connect(new CreateNewVersionMojo());
        mojo.setJiraURL(base);
        mojo.setDevelopmentVersion("2.0-SNAPSHOT");
        mojo.execute();

        jira.verify(postRequestedFor(urlPathEqualTo("/rest/api/latest/version"))
                .withRequestBody(equalToJson("{\"name\":\"2.0\",\"project\":\"KEY\"}", true, true)));
    }
}
