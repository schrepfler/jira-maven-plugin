// The failure must come from the plugin reporting the Jira error, not from loading the plugin.
def log = new File(basedir, 'build.log').getText('UTF-8')
assert log.contains('Jira request failed') : "Expected the build to fail with 'Jira request failed'"
assert !log.contains('Unable to load the mojo') : "The plugin's goal could not be loaded"
return true
