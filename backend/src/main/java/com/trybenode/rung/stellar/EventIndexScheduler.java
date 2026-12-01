package com.trybenode.rung.stellar;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name="rung.event-index.enabled",havingValue="true")
public class EventIndexScheduler {
    private static final Logger log=LoggerFactory.getLogger(EventIndexScheduler.class);
    private final ContractEventIndex index;
    public EventIndexScheduler(ContractEventIndex index) { this.index=index; }
    @Scheduled(fixedDelayString="${rung.event-index.interval-ms:10000}")
    public void tick() {
        try { index.sync(); }
        catch (RuntimeException e) { log.warn("Contract event index sync failed; coverage remains incomplete"); }
    }
}
