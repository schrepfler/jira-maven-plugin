package net.sigmalab.maven.plugin.jira.formats;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

class GeneratorTest {

    @Test
    void oneLineSeparatorThroughout() {
        // Formats build some pieces with \n and others with the platform separator.
        assertThat(Generator.withLineSeparator("a\nb\r\nc\n", "\r\n"), is("a\r\nb\r\nc\r\n"));
        assertThat(Generator.withLineSeparator("a\nb\r\nc\n", "\n"), is("a\nb\nc\n"));
    }
}
