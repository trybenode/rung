package com.trybenode.rung.job;

import com.trybenode.rung.stellar.OnChainJobReader;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ContractActionReadinessTest {
    private OnChainJobReader chain;
    private OnChainJobReader.JobView job;
    private OnChainJobReader.Dispute dispute;

    @BeforeEach
    void setUp() {
        chain = mock(OnChainJobReader.class);
        job = new OnChainJobReader.JobView(7, "client", "worker", "arbiter", "token", "100",
                "Active", terms(), List.of(new OnChainJobReader.MilestoneView("100", "Submitted", "a".repeat(64), 100)), 100);
        dispute = new OnChainJobReader.Dispute(new OnChainJobReader.Job("client", "worker", "arbiter", 1),
                7, 0, "100", "a".repeat(64), 100, 100, List.of(), List.of(), 0, terms(), "token");
        when(chain.getDispute(7, 0)).thenReturn(dispute);
    }

    @Test
    void reviewWindowActionsRespectExactBoundary() {
        when(chain.latestLedgerTime()).thenReturn(119L);
        assertThrows(ResponseStatusException.class,
                () -> ContractActionReadiness.requireReady(chain, job, "claim_after_window", 0));
        ContractActionReadiness.requireReady(chain, job, "raise_dispute", 0);

        when(chain.latestLedgerTime()).thenReturn(120L);
        ContractActionReadiness.requireReady(chain, job, "claim_after_window", 0);
        var closed = assertThrows(ResponseStatusException.class,
                () -> ContractActionReadiness.requireReady(chain, job, "raise_dispute", 0));
        assertTrue(closed.getReason().contains("review period has ended"));
    }

    @Test
    void evidenceAndArbiterWindowsRespectExactBoundaries() {
        var disputed = withMilestone("Disputed");
        when(chain.latestLedgerTime()).thenReturn(119L);
        assertThrows(ResponseStatusException.class,
                () -> ContractActionReadiness.requireReady(chain, disputed, "resolve_dispute", 0));
        ContractActionReadiness.requireReady(chain, disputed, "add_evidence", 0);
        assertThrows(ResponseStatusException.class,
                () -> ContractActionReadiness.requireReady(chain, disputed, "arbiter_timeout", 0));

        when(chain.latestLedgerTime()).thenReturn(120L);
        ContractActionReadiness.requireReady(chain, disputed, "resolve_dispute", 0);
        var evidenceClosed = assertThrows(ResponseStatusException.class,
                () -> ContractActionReadiness.requireReady(chain, disputed, "add_evidence", 0));
        assertTrue(evidenceClosed.getReason().contains("evidence window has closed"));

        when(chain.latestLedgerTime()).thenReturn(149L);
        assertThrows(ResponseStatusException.class,
                () -> ContractActionReadiness.requireReady(chain, disputed, "arbiter_timeout", 0));
        when(chain.latestLedgerTime()).thenReturn(150L);
        ContractActionReadiness.requireReady(chain, disputed, "arbiter_timeout", 0);
    }

    @Test
    void inactivityReclaimWaitsForDeadlineAndRejectsOpenMilestones() {
        when(chain.latestLedgerTime()).thenReturn(1099L);
        assertThrows(ResponseStatusException.class,
                () -> ContractActionReadiness.requireReady(chain, withStatus("Active"), "reclaim_inactive", null));
        when(chain.latestLedgerTime()).thenReturn(1100L);
        ContractActionReadiness.requireReady(chain, withStatus("Active"), "reclaim_inactive", null);
        assertThrows(ResponseStatusException.class,
                () -> ContractActionReadiness.requireReady(chain, withStatus("Submitted"), "reclaim_inactive", null));
    }

    private OnChainJobReader.JobView withMilestone(String status) {
        return new OnChainJobReader.JobView(job.id(), job.client(), job.freelancer(), job.arbiter(), job.token(),
                job.total(), job.status(), job.terms(),
                List.of(new OnChainJobReader.MilestoneView("100", status, "a".repeat(64), 100)), job.lastActivity());
    }

    private OnChainJobReader.JobView withStatus(String milestoneStatus) {
        return new OnChainJobReader.JobView(job.id(), job.client(), job.freelancer(), job.arbiter(), job.token(),
                job.total(), job.status(), job.terms(),
                List.of(new OnChainJobReader.MilestoneView("100", milestoneStatus, "a".repeat(64), 100)), 100);
    }

    private static OnChainJobReader.Terms terms() {
        return new OnChainJobReader.Terms("20", "20", "30", "1000", "0");
    }
}
