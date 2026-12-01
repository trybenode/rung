package com.trybenode.rung.reputation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name="rung.reputation.enabled",havingValue="true")
public class ReputationScheduler {
    private static final Logger log=LoggerFactory.getLogger(ReputationScheduler.class);
    private final ReputationService reputation;
    public ReputationScheduler(ReputationService reputation) { this.reputation=reputation; }
    @Scheduled(fixedDelayString="${rung.reputation.interval-ms:60000}")
    public void tick() {
        try { for (String wallet:reputation.automaticProfiles()) reputation.recompute(wallet); }
        catch (RuntimeException e) { log.warn("Reputation recalculation unavailable; existing tiers were retained"); }
    }
}
