
package com.trybenode.rung.repository;

import com.trybenode.rung.entity.FreelancerProfile;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FreelancerRepository
        extends JpaRepository<FreelancerProfile, String> {
}
