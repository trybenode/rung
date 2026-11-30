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
        service = new FreelancerService(repository, mock(org.springframework.jdbc.core.JdbcTemplate.class));
    }

    @Test
    void testGetFreelancerProfile() {
        String address = org.stellar.sdk.KeyPair.random().getAccountId();

        FreelancerProfile profile = new FreelancerProfile(address);

        when(repository.findById(address))
                .thenReturn(Optional.of(profile));

        FreelancerResponse result = service.getFreelancerProfile(address);

        assertEquals("New", result.tier());
        assertFalse(result.verified());
        assertEquals(0, result.completedJobs());

        verify(repository).findById(address);
    }

    @Test
    void shouldReturn404WhenFreelancerDoesNotExist() {
        String address = org.stellar.sdk.KeyPair.random().getAccountId();

        when(repository.findById(address))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.getFreelancerProfile(address));

        assertEquals(404,
                exception.getStatusCode().value());
    }

    @Test
    void newProfileMustStartUnverified() {
        String address = org.stellar.sdk.KeyPair.random().getAccountId();

        when(repository.findById(address))
                .thenReturn(Optional.empty());

        when(repository.save(any(FreelancerProfile.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        FreelancerResponse response = service.createMyProfile(address);

        assertFalse(response.verified());
        assertEquals("New", response.tier());
        assertEquals(0, response.completedJobs());

        verify(repository).save(any(FreelancerProfile.class));
    }

    @Test 
    void invalidAuthenticatedSubjectIsRejected(){
        assertThrows(
            ResponseStatusException.class,
            () -> service.createMyProfile("invalid-address, unverified-user@example.com")
        );

     verifyNoInteractions(repository); 
    }
}
