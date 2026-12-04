package net.sigmalab.maven.plugin.jira.client;

import java.util.List;

/**
 * Whether Jira Cloud lets a version be released now, as its Releases page shows it: approvals and custom release
 * stages. Read from Jira Cloud's GraphQL API; Jira Server and Data Center have neither.
 *
 * @param canRelease false when Jira holds the release back, for example until approvers have approved it
 * @param blockedReason Jira's reason when it holds the release back; may be null
 * @param stages the custom release stages between Planned and Released, in order; empty when none are set
 * @param currentStage the stage the version is in, such as Planned; null when Jira did not say
 */
public record ReleaseReadiness(boolean approvalsRequired, boolean hasApproval, boolean canRelease,
        String blockedReason, List<String> stages, String currentStage) {

    public ReleaseReadiness {
        stages = stages != null ? List.copyOf(stages) : List.of();
    }
}
