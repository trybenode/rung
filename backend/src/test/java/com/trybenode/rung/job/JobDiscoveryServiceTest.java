package com.trybenode.rung.job;

import com.trybenode.rung.stellar.ContractEventIndex;
import com.trybenode.rung.stellar.OnChainJobReader;
import java.sql.ResultSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JobDiscoveryServiceTest {
    @SuppressWarnings({"unchecked","rawtypes"})
    @Test void returnsOnlyCurrentOnChainParticipants() throws Exception {
        var jdbc=mock(JdbcTemplate.class); var chain=mock(OnChainJobReader.class); var index=mock(ContractEventIndex.class);
        when(jdbc.query(startsWith("SELECT e.job_id"),any(RowMapper.class),any(Object[].class))).thenAnswer(call->{
            RowMapper mapper=call.getArgument(1); var first=mock(ResultSet.class); var second=mock(ResultSet.class);
            when(first.getLong(1)).thenReturn(1L); when(first.getString(2)).thenReturn("Mine");
            when(second.getLong(1)).thenReturn(2L); when(second.getString(2)).thenReturn("Private");
            return List.of(mapper.mapRow(first,0),mapper.mapRow(second,1));
        });
        when(chain.getJobView(1)).thenReturn(new OnChainJobReader.JobView(1,"me","worker","arbiter","token","5","Active",null,List.of(),0));
        when(chain.getJobView(2)).thenReturn(new OnChainJobReader.JobView(2,"other","worker","arbiter","token","5","Active",null,List.of(),0));
        when(index.status()).thenReturn(new ContractEventIndex.Status("CURRENT",1,2,2L));
        var result=new JobDiscoveryService(jdbc,chain,index,"contract").list("me",0);
        assertEquals(List.of(new JobDiscoveryService.Item(1,"Mine","Active")),result.items());
        assertEquals("CURRENT",result.indexState()); assertNull(result.nextJobId());
    }
}
