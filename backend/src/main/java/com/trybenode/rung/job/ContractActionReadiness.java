package com.trybenode.rung.job;

import com.trybenode.rung.stellar.OnChainJobReader;
import java.math.BigInteger;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class ContractActionReadiness {
    private static final BigInteger MAX_U64 = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);

    private ContractActionReadiness() {}

    public static void requireReady(OnChainJobReader chain, OnChainJobReader.JobView job, String action, Integer index) {
        long now = chain.latestLedgerTime();
        switch (action) {
            case "reclaim_inactive" -> requireReclaimReady(job, now);
            case "claim_after_window", "raise_dispute", "add_evidence", "resolve_dispute", "arbiter_timeout" -> {
                var milestone = milestone(job, index);
                switch (action) {
                    case "claim_after_window", "raise_dispute" -> {
                        requireStatus(milestone.status(), "Submitted");
                        BigInteger deadline = deadline(milestone.submittedAt(), job.terms().reviewWindow());
                        if ("claim_after_window".equals(action) && BigInteger.valueOf(now).compareTo(deadline) < 0)
                            throw conflict("The review period is still open. Auto-release becomes available " + remaining(deadline, now) + ".");
                        if ("raise_dispute".equals(action) && BigInteger.valueOf(now).compareTo(deadline) >= 0)
                            throw conflict("The review period has ended, so a dispute can no longer be opened.");
                    }
                    case "add_evidence" -> {
                        requireStatus(milestone.status(), "Disputed");
                        var dispute = chain.getDispute(job.id(), index);
                        BigInteger deadline = deadline(dispute.raisedAt(), dispute.terms().disputeWindow());
                        if (BigInteger.valueOf(now).compareTo(deadline) >= 0)
                            throw conflict("The evidence window has closed. No more evidence can be added.");
                    }
                    case "resolve_dispute" -> {
                        requireStatus(milestone.status(), "Disputed");
                        requireEvidenceWindowClosed(chain, chain.getDispute(job.id(), index), now);
                    }
                    case "arbiter_timeout" -> {
                        requireStatus(milestone.status(), "Disputed");
                        var dispute = chain.getDispute(job.id(), index);
                        BigInteger evidenceDeadline = deadline(dispute.raisedAt(), dispute.terms().disputeWindow());
                        BigInteger timeoutDeadline = saturatingAdd(evidenceDeadline, unsigned(dispute.terms().arbiterWindow()));
                        if (BigInteger.valueOf(now).compareTo(timeoutDeadline) < 0)
                            throw conflict("The arbiter's decision window is still open. The fallback split becomes available " + remaining(timeoutDeadline, now) + ".");
                    }
                    default -> throw new IllegalStateException("Unhandled timed contract action");
                }
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This action does not need a deadline check.");
        }
    }

    public static void requireEvidenceWindowClosed(OnChainJobReader chain, OnChainJobReader.Dispute dispute) {
        requireEvidenceWindowClosed(chain, dispute, chain.latestLedgerTime());
    }

    private static void requireEvidenceWindowClosed(OnChainJobReader chain, OnChainJobReader.Dispute dispute, long now) {
        BigInteger deadline = deadline(dispute.raisedAt(), dispute.terms().disputeWindow());
        if (BigInteger.valueOf(now).compareTo(deadline) < 0)
            throw conflict("The evidence window is still open. The arbiter can submit a decision " + remaining(deadline, now) + ".");
    }

    private static void requireReclaimReady(OnChainJobReader.JobView job, long now) {
        if (!"Active".equals(job.status())) throw conflict("Only an active job can be reclaimed for inactivity.");
        if (job.milestones().stream().anyMatch(m -> List.of("Submitted", "Disputed").contains(m.status())))
            throw conflict("This job has a submitted or disputed milestone and cannot be reclaimed for inactivity.");
        BigInteger deadline = deadline(job.lastActivity(), job.terms().inactivityWindow());
        if (BigInteger.valueOf(now).compareTo(deadline) < 0)
            throw conflict("The inactivity period has not elapsed. Reclaim becomes available " + remaining(deadline, now) + ".");
    }

    private static OnChainJobReader.MilestoneView milestone(OnChainJobReader.JobView job, Integer index) {
        if (index == null || index < 0 || index >= job.milestones().size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid milestone index is required.");
        return job.milestones().get(index);
    }

    private static void requireStatus(String actual, String expected) {
        if (!expected.equals(actual))
            throw conflict("This action is no longer available because the milestone state changed. Reload the job and try again.");
    }

    private static BigInteger deadline(long timestamp, String duration) {
        if (timestamp < 0) throw unavailable();
        return saturatingAdd(BigInteger.valueOf(timestamp), unsigned(duration));
    }

    private static BigInteger unsigned(String value) {
        try {
            BigInteger parsed = new BigInteger(value);
            if (parsed.signum() < 0 || parsed.compareTo(MAX_U64) > 0) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException | NullPointerException e) {
            throw unavailable();
        }
    }

    private static BigInteger saturatingAdd(BigInteger left, BigInteger right) {
        return left.add(right).min(MAX_U64);
    }

    private static String remaining(BigInteger deadline, long now) {
        long seconds = deadline.subtract(BigInteger.valueOf(now)).max(BigInteger.ONE).min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
        if (seconds < 60) return "in less than a minute";
        long minutes = seconds / 60 + (seconds % 60 == 0 ? 0 : 1);
        if (minutes < 60) return "in about " + minutes + (minutes == 1 ? " minute" : " minutes");
        long hours = minutes / 60 + (minutes % 60 == 0 ? 0 : 1);
        if (hours < 48) return "in about " + hours + (hours == 1 ? " hour" : " hours");
        long days = hours / 24 + (hours % 24 == 0 ? 0 : 1);
        return "in about " + days + (days == 1 ? " day" : " days");
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The contract deadline is unavailable. Refresh the job and try again.");
    }
}
