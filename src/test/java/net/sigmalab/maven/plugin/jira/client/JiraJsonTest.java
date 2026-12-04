package net.sigmalab.maven.plugin.jira.client;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** Response shapes that differ between Jira versions. */
class JiraJsonTest {

    @Test
    void timestampsWithAndWithoutColonInTheOffset() {
        OffsetDateTime expected = OffsetDateTime.of(2026, 12, 1, 10, 0, 0, 0, ZoneOffset.ofHours(1));

        assertThat(JiraJson.timestamp("2026-12-01T10:00:00.000+0100"), is(expected));
        assertThat(JiraJson.timestamp("2026-12-01T10:00:00.000+01:00"), is(expected));
        assertThat(JiraJson.timestamp("2026-12-01T10:00:00+0100"), is(expected));
        assertThat(JiraJson.timestamp(null), is(nullValue()));
    }

    @Test
    void userWithOnlyAName() {
        JiraIssue issue = JiraJson.issue(JiraJson.parse(
                "{\"key\":\"KEY-1\",\"fields\":{\"assignee\":{\"name\":\"jdoe\"},\"reporter\":{\"displayName\":\"Max\"}}}"),
                Map.of());

        assertThat(issue.assignee().display(), is("jdoe"));
        assertThat(issue.reporter().display(), is("Max"));
    }

    @Test
    void customFieldWithoutNamesKeepsItsId() {
        JiraIssue issue = JiraJson.issue(JiraJson.parse(
                "{\"key\":\"KEY-1\",\"fields\":{\"customfield_1\":\"x\"}}"), Map.of());

        assertThat(issue.field("customfield_1").name(), is("customfield_1"));
    }
}
