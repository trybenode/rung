package com.trybenode.rung.stellar;

import java.util.List;

/** Contract state is authoritative; the database only holds off-chain metadata. */
public interface OnChainJobReader {
    record Job(String client, String freelancer, String arbiter, int milestoneCount) {}
    record MilestoneView(String amount,String status,String evidenceHash,long submittedAt) {}
    record JobView(long id,String client,String freelancer,String arbiter,String token,String total,String status,
                   Terms terms,List<MilestoneView> milestones,long lastActivity) {}
    record Terms(String reviewWindow, String disputeWindow, String arbiterWindow, String inactivityWindow, String arbiterFee) {}
    record Dispute(Job job, long jobId, int index, String amount, String submissionHash,
                   long submittedAt, long raisedAt, List<String> clientEvidence, List<String> freelancerEvidence, long evidenceVersion, Terms terms, String token) {}
    long latestLedgerTime();
    Job getJob(long id);
    JobView getJobView(long id);
    Dispute getDispute(long id, int index);
    Dispute getDisputeAtLeast(long id, int index, long minimumLedger);
}
