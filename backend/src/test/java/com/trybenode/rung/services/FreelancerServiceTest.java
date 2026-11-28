package com.trybenode.rung.services;

import com.trybenode.rung.dto.FreelancerResponse;
import com.trybenode.rung.entity.FreelancerProfile;
import com.trybenode.rung.repository.FreelancerRepository;
import com.trybenode.rung.service.FreelancerService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FreelancerServiceTest {
    private FreelancerRepository repository;
    private FreelancerService service;

    @BeforeEach
    void setUp() {
        repository = mock(FreelancerRepository.class);
        service = new FreelancerService(repository);
    }

    @Test
    void testGetFreelancerProfile() {
        String address = "G" + "A".repeat(55);

        FreelancerProfile profile = new FreelancerProfile(address);

        when(repository.findById(address))
                .thenReturn(Optional.of(profile));

        FreelancerResponse result = service.getFreelancer(address);

        assertEquals("New", result.tier());
        assertFalse(result.verified());
        assertEquals(0, result.completedJobs());

        verify(repository).findById(address);
    }

    @Test
    void shouldReturn404WhenFreelancerDoesNotExist() {
        String address = "G" + "A".repeat(55);

        when(repository.findById(address))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.getFreelancer(address));

        assertEquals(404,
                exception.getStatusCode().value());
    }
}
