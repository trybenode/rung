package com.trybenode.rung.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

@Entity
@Table(name = "freelancer_profiles")

public class FreelancerProfile {
    @Id
    @Column(name = "address", length = 56, nullable = false)
    private String address;

    @Column(name = "verified", nullable = false)
    private boolean verified;

    @Column(name = "tier", nullable = false, length = 20)
    private String tier;

    @Column(name = "completed_jobs", nullable = false)
    private int completedJobs;

    @Column(name = "disputes_lost", nullable = false)
    private int disputesLost;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected FreelancerProfile() {
        // Required by JPA
    }

    public FreelancerProfile(String address) {
        this.address = address;
        this.verified = false;
        this.tier = "New";
        this.completedJobs = 0;
        this.disputesLost = 0;
    }

    public void verify(String tier) {
        this.verified = true;
        this.tier = tier;
    }

    public String getAddress() {
        return address;
    }

    public boolean isVerified() {
        return verified;
    }

    public String getTier() {
        return tier;
    }

    public int getCompletedJobs() {
        return completedJobs;
    }

    public int getDisputesLost() {
        return disputesLost;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

}
