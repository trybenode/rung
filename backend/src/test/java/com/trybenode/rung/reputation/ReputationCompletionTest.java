package com.trybenode.rung.reputation;

import com.trybenode.rung.stellar.OnChainJobReader;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReputationCompletionTest {
    private OnChainJobReader.JobView job(String secondStatus) {
        return new OnChainJobReader.JobView(1,"client","worker","arbiter","token","200","Completed",null,
                List.of(new OnChainJobReader.MilestoneView("100","Released","",0),new OnChainJobReader.MilestoneView("100",secondStatus,"",0)),0);
    }
    @Test void usesLastDistinctConfirmedReleaseTime() {
        var first=OffsetDateTime.parse("2026-01-01T00:00:00Z"); var last=first.plusMinutes(2);
        assertEquals(last,ReputationService.completion(job("Released"),List.of(
                new ReputationService.Release("milestone_released",0,null,first),
                new ReputationService.Release("dispute_resolved",1,"ToFreelancer",last))));
    }
    @Test void missingDuplicateAndSplitEventsNeverCount() {
        var at=OffsetDateTime.parse("2026-01-01T00:00:00Z");
        var release=new ReputationService.Release("milestone_released",0,null,at);
        assertNull(ReputationService.completion(job("Released"),List.of(release)));
        assertNull(ReputationService.completion(job("Released"),List.of(release,release)));
        assertNull(ReputationService.completion(job("Split"),List.of(release,new ReputationService.Release("arbiter_timed_out",1,null,at))));
    }
}
