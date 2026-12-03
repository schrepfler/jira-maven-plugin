package net.sigmalab.maven.plugin.jira.integration;

/** Reads the live-Jira test settings from system properties, falling back to environment variables. */
final class LiveJiraSettings {

    private LiveJiraSettings() {
    }

    /**
     * @return the setting, or null when it is unset, blank, or an unresolved Maven expression such as
     *         {@code ${jira.url}} (what failsafe passes when the property was not given)
     */
    static String setting(String property, String environmentVariable) {
        String value = System.getProperty(property);
        if ( isUnset(value) ) {
            value = System.getenv(environmentVariable);
        }
        return isUnset(value) ? null : value.trim();
    }

    private static boolean isUnset(String value) {
        return value == null || value.trim().isEmpty() || value.trim().startsWith("${");
    }
}
