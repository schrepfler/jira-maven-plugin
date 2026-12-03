package net.sigmalab.maven.plugin.jira.wiremock;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import net.sigmalab.maven.plugin.jira.GenerateReleaseNotesMojo;

/** Release-note columns and grouping (#48), with issues parsed by the real client from Jira-shaped JSON. */
class ReleaseNoteColumnsTest {

    @RegisterExtension
    static WireMockExtension jira = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @TempDir
    Path tempDir;

    private String api;

    @BeforeEach
    void setUp() {
        api = jira.baseUrl() + "/rest/api/2";
        jira.stubFor(get(urlPathEqualTo("/rest/api/latest/search")).willReturn(okJson("{\"startAt\":0,\"maxResults\":100,"
                + "\"total\":4,\"names\":{\"customfield_10010\":\"Team\",\"customfield_10020\":\"Platforms\"},\"schema\":{},"
                + "\"issues\":[" + issue(1, "Bug", "Crash | on start", "High", "Ann Lee", "\"value\":\"Payments\"", "Core")
                + "," + issue(2, "Story", "Pay by card", "Medium", null, "\"value\":\"Payments\"", null)
                + "," + issue(3, "Bug", "Wrong total", null, "Bo Chen", null, "Core\",\"UI")
                + "," + issue(4, "Task", "Upgrade <libs>", "Low", null, null, null) + "]}")));
    }

    private String issue(int n, String type, String summary, String priority, String assignee, String team,
            String components) {
        StringBuilder f = new StringBuilder();
        f.append("\"summary\":\"").append(summary).append("\",");
        f.append("\"issuetype\":{\"self\":\"").append(api).append("/issuetype/").append(type.length())
                .append("\",\"id\":\"").append(type.length()).append("\",\"name\":\"").append(type)
                .append("\",\"subtask\":false,\"description\":\"\",\"iconUrl\":\"").append(api).append("/i.png\"},");
        f.append("\"status\":{\"self\":\"").append(api).append("/status/1\",\"id\":\"1\",\"name\":\"Done\",")
                .append("\"description\":\"\",\"iconUrl\":\"").append(api).append("/s.png\"},");
        f.append("\"priority\":").append(priority == null ? "null" : "{\"self\":\"" + api + "/priority/" + priority.length()
                + "\",\"id\":\"" + priority.length() + "\",\"name\":\"" + priority + "\",\"iconUrl\":\"" + api + "/p.png\"}").append(',');
        f.append("\"assignee\":").append(assignee == null ? "null" : "{\"self\":\"" + api + "/user?username=u" + n
                + "\",\"name\":\"u" + n + "\",\"displayName\":\"" + assignee + "\",\"active\":true,"
                + "\"avatarUrls\":{\"48x48\":\"" + api + "/a.png\",\"16x16\":\"" + api + "/a16.png\"}}").append(',');
        f.append("\"customfield_10010\":").append(team == null ? "null" : "{\"self\":\"" + api + "/customFieldOption/1\","
                + team + ",\"id\":\"1\"}").append(',');
        f.append("\"customfield_10020\":[{\"value\":\"Linux\"},{\"value\":\"macOS\"}],");
        f.append("\"components\":[");
        if ( components != null ) {
            String[] names = components.split("\",\"");
            for ( int c = 0; c < names.length; c++ ) {
                f.append(c > 0 ? "," : "").append("{\"self\":\"").append(api).append("/component/").append(c)
                        .append("\",\"id\":\"").append(c).append("\",\"name\":\"").append(names[c]).append("\"}");
            }
        }
        f.append("],");
        f.append("\"project\":{\"self\":\"").append(api).append("/project/10000\",\"id\":\"10000\",\"key\":\"KEY\",\"name\":\"Key\"},");
        f.append("\"created\":\"2026-12-01T10:00:00.000+0000\",\"updated\":\"2026-12-02T10:00:00.000+0000\",");
        f.append("\"labels\":[\"backend\"],\"fixVersions\":[],\"versions\":[],\"issuelinks\":[],\"subtasks\":[],\"attachment\":[],");
        f.append("\"comment\":{\"comments\":[]},\"worklog\":{\"worklogs\":[]},");
        f.append("\"watches\":{\"self\":\"").append(api).append("/w\",\"watchCount\":0,\"isWatching\":false},");
        f.append("\"votes\":{\"self\":\"").append(api).append("/v\",\"votes\":0,\"hasVoted\":false}");
        return "{\"id\":\"" + (10000 + n) + "\",\"key\":\"KEY-" + n + "\",\"self\":\"" + api + "/issue/" + (10000 + n)
                + "\",\"expand\":\"\",\"fields\":{" + f + "}}";
    }

    private List<String> generate(String format, List<String> columns, String groupBy) throws Exception {
        File target = tempDir.resolve("notes").toFile();
        GenerateReleaseNotesMojo mojo = new GenerateReleaseNotesMojo();
        mojo.setJiraURL(jira.baseUrl());
        mojo.setJiraProjectKey("KEY");
        mojo.setJiraUser("user");
        mojo.setJiraPassword("secret");
        mojo.setReleaseVersion("1.0");
        mojo.setJqlTemplate("project = ''{0}'' AND fixVersion = ''{1}''");
        mojo.setFormat(format);
        mojo.setTargetFile(target);
        mojo.setColumns(columns);
        mojo.setGroupBy(groupBy);
        mojo.execute();
        return Files.readAllLines(target.toPath());
    }

    @Test
    void markdownWithChosenColumnsAndCustomField() throws Exception {
        List<String> lines = generate("MarkDownGenerator",
                Arrays.asList("key", "type", "summary", "priority", "assignee", "components", "customfield_10010",
                        "customfield_10020", "created"), null);

        String link = "[KEY-1](" + jira.baseUrl() + "/browse/KEY-1)";
        assertThat(lines.get(0), is("| ISSUE KEY | TYPE | SUMMARY | PRIORITY | ASSIGNEE | COMPONENTS | TEAM | PLATFORMS | CREATED |"));
        assertThat(lines.get(1), is("|-----------|------|---------|----------|----------|------------|------|-----------|---------|"));
        assertThat(lines.get(2), is("| " + link + " | Bug | Crash \\| on start | High | Ann Lee | Core | Payments | Linux, macOS | 2026-12-01 |"));
        assertThat(lines.get(4), is("| [KEY-3](" + jira.baseUrl() + "/browse/KEY-3) | Bug | Wrong total |  | Bo Chen | Core, UI |  | Linux, macOS | 2026-12-01 |"));
    }

    @Test
    void groupedByTypeInOrderOfFirstAppearance() throws Exception {
        List<String> lines = generate("MarkDownGenerator", null, "type");

        String url = jira.baseUrl() + "/browse/";
        assertThat(String.join("\n", lines), is(String.join("\n",
                "### Bug", "",
                "| ISSUE KEY | SUMMARY |", "|-----------|---------|",
                "| [KEY-1](" + url + "KEY-1) | Crash \\| on start |",
                "| [KEY-3](" + url + "KEY-3) | Wrong total |",
                "",
                "### Story", "",
                "| ISSUE KEY | SUMMARY |", "|-----------|---------|",
                "| [KEY-2](" + url + "KEY-2) | Pay by card |",
                "",
                "### Task", "",
                "| ISSUE KEY | SUMMARY |", "|-----------|---------|",
                "| [KEY-4](" + url + "KEY-4) | Upgrade <libs> |")));
    }

    @Test
    void plainTextGroupedByCustomFieldWithEmptyGroup() throws Exception {
        List<String> lines = generate("PlainTextGenerator", Arrays.asList("key", "summary", "status"), "customfield_10010");

        assertThat(String.join("\n", lines), is(String.join("\n",
                "Payments", "--------",
                "ISSUE KEY\tSUMMARY\tSTATUS",
                "[KEY-1]\tCrash | on start\tDone",
                "[KEY-2]\tPay by card\tDone",
                "",
                "(none)", "------",
                "ISSUE KEY\tSUMMARY\tSTATUS",
                "[KEY-3]\tWrong total\tDone",
                "[KEY-4]\tUpgrade <libs>\tDone")));
    }

    @Test
    void htmlEscapesColumnValues() throws Exception {
        String html = String.join("\n", generate("HtmlGenerator", Arrays.asList("key", "summary", "labels"), "type"));

        assertThat(html, containsString("<h3>Task</h3>"));
        assertThat(html, containsString("<tr><th>Key</th><th>Summary</th><th>Labels</th></tr>"));
        assertThat(html, containsString("<td>Upgrade &lt;libs&gt;</td><td>backend</td></tr>"));
    }

    @Test
    void unknownColumnFailsBeforeContactingJira() {
        MojoFailureException e = assertThrows(MojoFailureException.class,
                () -> generate("MarkDownGenerator", Arrays.asList("key", "sumary"), null));
        assertThat(e.getMessage(), containsString("Unknown release-notes column(s) [sumary]"));
        assertThat(jira.getAllServeEvents().size(), is(0));
    }

    @Test
    void unknownGroupByFails() {
        assertThrows(MojoFailureException.class, () -> generate("MarkDownGenerator", null, "colour"));
    }
}
