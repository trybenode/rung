package com.trybenode.rung.job;

import com.trybenode.rung.stellar.OnChainJobReader;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JobMetadataServiceTest {
    JdbcTemplate jdbc;
    OnChainJobReader chain;
    JobMetadataService service;
    JobMetadataService.Create request;
    @BeforeEach void setUp() {
        jdbc = mock(JdbcTemplate.class);
        chain = mock(OnChainJobReader.class);
        service = new JobMetadataService(jdbc, chain);
        request = new JobMetadataService.Create(1L, "Website", "Build a website", List.of(new JobMetadataService.Milestone("Design", "Approved design")));
        when(chain.getJob(1L)).thenReturn(new OnChainJobReader.Job("client", "worker", "arbiter", 1));
    }
    @Test void onlyOnChainClientCanCreate() {
        assertThrows(ResponseStatusException.class, () -> service.create(request, "worker"));
        verifyNoInteractions(jdbc);
    }
    @Test void milestoneCountMustMatchOnChainState() {
        when(chain.getJob(1L)).thenReturn(new OnChainJobReader.Job("client", "worker", "arbiter", 2));
        assertThrows(ResponseStatusException.class, () -> service.create(request, "client"));
        verifyNoInteractions(jdbc);
    }
    @Test void clientCanCreateMetadataWithoutWritingPaymentState() {
        var result = service.create(request, "client");
        assertEquals("Website", result.title());
        verify(jdbc).update(startsWith("INSERT INTO job_metadata"), any(Object[].class));
        verify(jdbc).update(startsWith("INSERT INTO milestone_metadata"), any(Object[].class));
    }
    @Test void nonparticipantsCannotRead() {
        assertThrows(ResponseStatusException.class, () -> service.get(1, "stranger", false));
        assertThrows(ResponseStatusException.class, () -> service.get(1, "arbiter", false));
        verifyNoInteractions(jdbc);
    }
}
