package net.sigmalab.maven.plugin.jira.commits;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

class ConventionalCommitTest {

    private static final String HASH = "0123456789abcdef0123456789abcdef01234567";

    private static ConventionalCommit parse(String message) {
        return ConventionalCommit.parse(HASH, message, "KEY").orElseThrow();
    }

    @Test
    void typeScopeAndDescription() {
        ConventionalCommit c = parse("feat(pay): card payments KEY-7\n\nLonger body.\n");

        assertThat(c.type(), is("feat"));
        assertThat(c.scope(), is("pay"));
        assertThat(c.description(), is("card payments KEY-7"));
        assertThat(c.isBreaking(), is(false));
        assertThat(c.issueKeys(), contains("KEY-7"));
        assertThat(c.shortHash(), is("0123456"));
        assertThat(c.header(), is("feat(pay): card payments KEY-7"));
    }

    @Test
    void withoutScope() {
        ConventionalCommit c = parse("fix: totals");

        assertThat(c.scope(), is(nullValue()));
        assertThat(c.header(), is("fix: totals"));
    }

    @Test
    void typeIsLowerCased() {
        assertThat(parse("Feat: shout").type(), is("feat"));
    }

    @Test
    void breakingWithBang() {
        ConventionalCommit c = parse("feat(api)!: replace search");

        assertThat(c.isBreaking(), is(true));
        assertThat(c.header(), is("feat(api)!: replace search"));
    }

    @Test
    void breakingWithFooters() {
        assertThat(parse("refactor: drop v1\n\nBREAKING CHANGE: v1 is gone").isBreaking(), is(true));
        assertThat(parse("refactor: drop v1\n\nBREAKING-CHANGE: v1 is gone").isBreaking(), is(true));
        // A footer marks the header as breaking too.
        assertThat(parse("refactor: drop v1\n\nBREAKING CHANGE: v1 is gone").header(), is("refactor!: drop v1"));
        // Only a footer at the start of a line counts.
        assertThat(parse("docs: explain the BREAKING CHANGE: rule").isBreaking(), is(false));
    }

    @Test
    void notConventional() {
        for ( String message : new String[] { "Merge branch 'x'", "WIP", "fix totals", "feat(: broken", "feat:no space",
                "", "  " } ) {
            assertThat(message, ConventionalCommit.parse(HASH, message, "KEY"), is(Optional.empty()));
        }
    }

    @Test
    void issueKeysAnywhereOnceEachInOrder() {
        ConventionalCommit c = parse("fix: KEY-12 and KEY-3\n\nRefs KEY-12, KEY-1 and OTHER-5\nCloses: KEY-40");

        assertThat(c.issueKeys(), contains("KEY-12", "KEY-3", "KEY-1", "KEY-40"));
    }

    @Test
    void keysMustBeWholeAndOfThisProject() {
        assertThat(ConventionalCommit.issueKeys("XKEY-1 KEY-1a KEY- key-2 MYKEY-3", "KEY"), is(empty()));
        assertThat(ConventionalCommit.issueKeys("(KEY-1),[KEY-12]", "KEY"), contains("KEY-1", "KEY-12"));
    }

    @Test
    void shortHashOfShortInput() {
        assertThat(ConventionalCommit.parse("abc", "fix: x", "KEY").orElseThrow().shortHash(), is("abc"));
    }
}
