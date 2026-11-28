package com.trybenode.rung.dto;

public record FreelancerResponse(
    boolean verified,
    String tier,
    Long reviewWindowSecs,
    int completedJobs,
    int disputesLost  
) {
}