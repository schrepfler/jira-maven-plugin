package net.sigmalab.maven.plugin.jira.testClasses;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.instanceOf;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

import java.util.Collections;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.settings.Server;
import org.apache.maven.settings.Settings;
import org.apache.maven.settings.crypto.SettingsDecrypter;
import org.apache.maven.settings.crypto.SettingsDecryptionRequest;
import org.apache.maven.settings.crypto.SettingsDecryptionResult;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import com.atlassian.httpclient.api.Request;
import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.RestClientException;

import net.sigmalab.maven.plugin.jira.AbstractJiraMojo;
import net.sigmalab.maven.plugin.jira.JiraCredentials;
import net.sigmalab.maven.plugin.jira.auth.BearerTokenAuthenticationHandler;

/**
 * Error handling, settings.xml credentials, authentication choice and client lifecycle of {@link AbstractJiraMojo}.
 */
@RunWith(JUnit4.class)
public class AbstractJiraMojoTest {

    private static final String SERVER_ID = "jira";

    private JiraRestClient client;

    @Before
    public void setUp() {
        client = mock(JiraRestClient.class);
    }

    /** A mojo whose goal throws the given exception. */
    private static AbstractJiraMojo failingWith(RuntimeException failure) {
        AbstractJiraMojo mojo = new AbstractJiraMojo() {
            @Override
            public void doExecute(JiraRestClient restClient) throws MojoFailureException {
                throw failure;
            }
        };
        configure(mojo);
        return mojo;
    }

    private static void configure(AbstractJiraMojo mojo) {
        mojo.setJiraURL("https://jira.example.com");
        mojo.setJiraProjectKey("TEST");
        mojo.setSettingsKey(SERVER_ID);
    }

    private static Settings settingsWith(Server server) {
        Settings settings = new Settings();
        settings.addServer(server);
        return settings;
    }

    private static Server server(String username, String password, String token) {
        Server server = new Server();
        server.setId(SERVER_ID);
        server.setUsername(username);
        server.setPassword(password);
        if ( token != null ) {
            Xpp3Dom configuration = new Xpp3Dom("configuration");
            Xpp3Dom child = new Xpp3Dom("jiraPersonalAccessToken");
            child.setValue(token);
            configuration.addChild(child);
            server.setConfiguration(configuration);
        }
        return server;
    }

    // --- error handling -------------------------------------------------------------------------

    @Test
    public void jiraHttpErrorFailsTheBuild() {
        AbstractJiraMojo mojo = failingWith(new RestClientException(new RuntimeException("Unauthorized"), 401));
        mojo.setJiraUser("user");
        mojo.setJiraPassword("password");
        mojo.setJiraRestClient(client);

        try {
            mojo.execute();
            fail("A Jira HTTP error must fail the build");
        } catch (MojoExecutionException e) {
            assertThat(e.getMessage(), containsString("HTTP 401"));
            assertThat(e.getMessage(), containsString("Check the Jira credentials"));
            assertThat(e.getCause(), instanceOf(RestClientException.class));
        } catch (MojoFailureException e) {
            fail("Expected MojoExecutionException, got " + e);
        }
    }

    @Test
    public void unexpectedRuntimeExceptionFailsTheBuild() {
        AbstractJiraMojo mojo = failingWith(new IllegalStateException("connection reset"));
        mojo.setJiraUser("user");
        mojo.setJiraPassword("password");
        mojo.setJiraRestClient(client);

        try {
            mojo.execute();
            fail("An unexpected exception must fail the build");
        } catch (MojoExecutionException e) {
            assertThat(e.getMessage(), containsString("connection reset"));
        } catch (MojoFailureException e) {
            fail("Expected MojoExecutionException, got " + e);
        }
    }

    @Test
    public void injectedClientIsNotClosed() throws Exception {
        TestAbstractJiraMojo mojo = new TestAbstractJiraMojo();
        configure(mojo);
        mojo.setJiraUser("user");
        mojo.setJiraPassword("password");
        mojo.setJiraRestClient(client);

        mojo.execute();

        verify(client, never()).close();
    }

    @Test
    public void skipDoesNothing() throws Exception {
        AbstractJiraMojo mojo = failingWith(new IllegalStateException("must not run"));
        mojo.setJiraRestClient(client);
        mojo.setSkip(true);

        mojo.execute();

        verifyNoInteractions(client);
    }

    // --- settings.xml ---------------------------------------------------------------------------

    @Test
    public void tokenInServerConfigurationIsUsed() throws Exception {
        TestAbstractJiraMojo mojo = new TestAbstractJiraMojo();
        configure(mojo);
        mojo.setSettings(settingsWith(server("user", null, "settings-token")));
        mojo.setJiraRestClient(client);

        mojo.execute();

        JiraCredentials credentials = mojo.getConnectionConfig().getCredentials();
        assertThat(credentials.getUsername().get(), is("user"));
        assertThat(credentials.getPersonalAccessToken().get(), is("settings-token"));
        assertFalse(credentials.getPassword().isPresent());
    }

    @Test
    public void tokenInServerConfigurationTakesPrecedenceOverServerPassword() throws Exception {
        TestAbstractJiraMojo mojo = new TestAbstractJiraMojo();
        configure(mojo);
        mojo.setSettings(settingsWith(server("user", "server-password", "settings-token")));
        mojo.setJiraRestClient(client);

        mojo.execute();

        JiraCredentials credentials = mojo.getConnectionConfig().getCredentials();
        assertThat(credentials.getPersonalAccessToken().get(), is("settings-token"));
        assertFalse(credentials.getPassword().isPresent());
    }

    @Test
    public void serverConfigurationWithoutTokenFallsBackToPassword() throws Exception {
        Server server = server("user", "server-password", null);
        server.setConfiguration(new Xpp3Dom("configuration"));

        TestAbstractJiraMojo mojo = new TestAbstractJiraMojo();
        configure(mojo);
        mojo.setSettings(settingsWith(server));
        mojo.setJiraRestClient(client);

        mojo.execute();

        JiraCredentials credentials = mojo.getConnectionConfig().getCredentials();
        assertThat(credentials.getPassword().get(), is("server-password"));
        assertFalse(credentials.getPersonalAccessToken().isPresent());
    }

    @Test
    public void explicitPasswordIsNotOverriddenBySettings() throws Exception {
        TestAbstractJiraMojo mojo = new TestAbstractJiraMojo();
        configure(mojo);
        mojo.setJiraUser("pom-user");
        mojo.setJiraPassword("pom-password");
        mojo.setSettings(settingsWith(server("user", null, "settings-token")));
        mojo.setJiraRestClient(client);

        mojo.execute();

        JiraCredentials credentials = mojo.getConnectionConfig().getCredentials();
        assertThat(credentials.getUsername().get(), is("pom-user"));
        assertThat(credentials.getPassword().get(), is("pom-password"));
        assertFalse(credentials.getPersonalAccessToken().isPresent());
    }

    @Test
    public void settingsSecretsAreDecrypted() throws Exception {
        SettingsDecrypter decrypter = mock(SettingsDecrypter.class);
        when(decrypter.decrypt(any(SettingsDecryptionRequest.class))).thenAnswer(call -> {
            Server encrypted = ((SettingsDecryptionRequest) call.getArgument(0)).getServers().get(0);
            Server decrypted = encrypted.clone();
            decrypted.setPassword("decrypted(" + encrypted.getPassword() + ")");
            SettingsDecryptionResult result = mock(SettingsDecryptionResult.class);
            when(result.getServer()).thenReturn(decrypted);
            when(result.getProblems()).thenReturn(Collections.emptyList());
            return result;
        });

        TestAbstractJiraMojo mojo = new TestAbstractJiraMojo();
        configure(mojo);
        mojo.setSettingsDecrypter(decrypter);
        mojo.setSettings(settingsWith(server("user", null, "{encrypted-token}")));
        mojo.setJiraRestClient(client);

        mojo.execute();

        assertThat(mojo.getConnectionConfig().getCredentials().getPersonalAccessToken().get(),
                is("decrypted({encrypted-token})"));
    }

    // --- authentication choice ------------------------------------------------------------------

    @Test
    public void tokenWithoutUsernameIsABearerToken() {
        assertTrue(JiraCredentials.of(null, null, "token").usesBearerToken());
    }

    @Test
    public void tokenWithUsernameUsesBasicAuthentication() {
        assertFalse(JiraCredentials.of("user@example.com", null, "api-token").usesBearerToken());
    }

    @Test
    public void passwordWithoutUsernameIsRejected() {
        try {
            JiraCredentials.of(null, "password", null);
            fail("A password needs a username");
        } catch (IllegalArgumentException e) {
            assertThat(e.getMessage(), containsString("JIRA Username is required"));
        }
    }

    @Test
    public void bearerHandlerSetsAuthorizationHeader() {
        Request.Builder builder = mock(Request.Builder.class);

        new BearerTokenAuthenticationHandler("secret-token").configure(builder);

        verify(builder).setHeader("Authorization", "Bearer secret-token");
    }

    @Test
    public void settingsWithoutMatchingServerLeaveCredentialsAlone() throws Exception {
        TestAbstractJiraMojo mojo = new TestAbstractJiraMojo();
        configure(mojo);
        mojo.setJiraPersonalAccessToken("pom-token");
        Settings settings = new Settings();
        settings.setServers(Collections.emptyList());
        mojo.setSettings(settings);
        mojo.setJiraRestClient(client);

        mojo.execute();

        assertTrue(mojo.getConnectionConfig().getCredentials().usesBearerToken());
    }
}
