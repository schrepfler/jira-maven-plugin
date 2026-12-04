package net.sigmalab.maven.plugin.jira;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.net.URI;
import java.util.Optional;

import org.apache.maven.settings.Proxy;
import org.apache.maven.settings.Settings;
import org.junit.jupiter.api.Test;

/** Which proxy of settings.xml is used to reach Jira. */
class SettingsProxyTest {

    private static final URI JIRA = URI.create("https://jira.example.com/jira");

    private static Proxy proxy(String id, String protocol, boolean active, String nonProxyHosts) {
        Proxy proxy = new Proxy();
        proxy.setId(id);
        proxy.setProtocol(protocol);
        proxy.setHost(id + ".proxy.example.com");
        proxy.setPort(3128);
        proxy.setActive(active);
        proxy.setNonProxyHosts(nonProxyHosts);
        return proxy;
    }

    private static String chosen(URI target, Proxy... proxies) {
        Settings settings = new Settings();
        for ( Proxy proxy : proxies ) {
            settings.addProxy(proxy);
        }
        Optional<Proxy> proxy = AbstractJiraMojo.settingsProxy(settings, target);
        return proxy.map(Proxy::getId).orElse(null);
    }

    @Test
    void noSettingsOrNoProxyMeansNone() {
        assertThat(AbstractJiraMojo.settingsProxy(null, JIRA).isPresent(), is(false));
        assertThat(chosen(JIRA), is((String) null));
    }

    @Test
    void httpProxyServesHttpsWhenThereIsNoHttpsProxy() {
        assertThat(chosen(JIRA, proxy("plain", "http", true, null)), is("plain"));
    }

    @Test
    void proxyOfTheSameProtocolWins() {
        assertThat(chosen(JIRA, proxy("plain", "http", true, null), proxy("secure", "https", true, null)), is("secure"));
        assertThat(chosen(URI.create("http://jira.example.com"), proxy("secure", "https", true, null),
                proxy("plain", "http", true, null)), is("plain"));
        // An https-only proxy is not used for plain http.
        assertThat(chosen(URI.create("http://jira.example.com"), proxy("secure", "https", true, null)), is((String) null));
    }

    @Test
    void inactiveProxiesAreSkipped() {
        assertThat(chosen(JIRA, proxy("off", "http", false, null), proxy("on", "http", true, null)), is("on"));
    }

    @Test
    void nonProxyHostsExcludeJira() {
        assertThat(chosen(JIRA, proxy("corp", "http", true, "localhost|*.example.com")), is((String) null));
        assertThat(chosen(JIRA, proxy("corp", "http", true, "localhost, JIRA.example.com")), is((String) null));
        assertThat(chosen(JIRA, proxy("corp", "http", true, "localhost|*.other.com")), is("corp"));
        assertThat(AbstractJiraMojo.isNonProxyHost("*.example.com", "example.com.evil.org"), is(false));
    }
}
