package br.com.lumenet.device;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TargetPolicyServiceTest {

    private AllowedTargetCidrRepository allowedTargetCidrRepository;
    private TargetPolicyAuditRepository targetPolicyAuditRepository;
    private TargetPolicyService service;

    @BeforeEach
    void setUp() {
        allowedTargetCidrRepository = mock(AllowedTargetCidrRepository.class);
        targetPolicyAuditRepository = mock(TargetPolicyAuditRepository.class);
        service = new TargetPolicyService(
                allowedTargetCidrRepository,
                targetPolicyAuditRepository,
                new AllowedTargetPolicy(List.of(), false)
        );
        when(allowedTargetCidrRepository.saveAndFlush(any(AllowedTargetCidr.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void normalizesCidrAndCreatesAnAuditEntryForTheActor() {
        service.addCidr("192.0.2.15/24", "admin-user");

        ArgumentCaptor<AllowedTargetCidr> cidrCaptor =
                ArgumentCaptor.forClass(AllowedTargetCidr.class);
        verify(allowedTargetCidrRepository).saveAndFlush(cidrCaptor.capture());
        assertEquals("192.0.2.0/24", cidrCaptor.getValue().getCidr());
        assertEquals("admin-user", cidrCaptor.getValue().getCreatedBy());

        ArgumentCaptor<TargetPolicyAudit> auditCaptor =
                ArgumentCaptor.forClass(TargetPolicyAudit.class);
        verify(targetPolicyAuditRepository).save(auditCaptor.capture());
        assertEquals("192.0.2.0/24", auditCaptor.getValue().getCidr());
        assertEquals(TargetPolicyAuditAction.ADD, auditCaptor.getValue().getAction());
        assertEquals("admin-user", auditCaptor.getValue().getActor());
    }

    @Test
    void rejectsNonLiteralAndOversizedNetworksBeforePersistence() {
        assertThrows(
                TargetPolicyException.class,
                () -> service.addCidr("example.com/24", "admin-user")
        );
        assertThrows(
                TargetPolicyException.class,
                () -> service.addCidr("192.0.2.0/23", "admin-user")
        );

        verifyNoInteractions(allowedTargetCidrRepository, targetPolicyAuditRepository);
    }

    @Test
    void rejectsNetworksContainingAddressesBlockedByRn02() {
        assertThrows(
                TargetPolicyException.class,
                () -> service.addCidr("192.0.0.192/32", "admin-user")
        );
        assertThrows(
                TargetPolicyException.class,
                () -> service.addCidr("169.254.1.1/32", "admin-user")
        );
        assertThrows(
                TargetPolicyException.class,
                () -> service.addCidr("127.0.0.1/32", "admin-user")
        );

        verifyNoInteractions(allowedTargetCidrRepository, targetPolicyAuditRepository);
    }

    @Test
    void removesCidrAndRecordsTheRemovalActor() {
        UUID id = UUID.randomUUID();
        AllowedTargetCidr cidr = new AllowedTargetCidr("192.0.2.0/24", "admin-user");
        when(allowedTargetCidrRepository.findByIdForUpdate(id)).thenReturn(Optional.of(cidr));

        service.removeCidr(id, "admin-user");

        verify(allowedTargetCidrRepository).delete(cidr);
        ArgumentCaptor<TargetPolicyAudit> auditCaptor =
                ArgumentCaptor.forClass(TargetPolicyAudit.class);
        verify(targetPolicyAuditRepository).save(auditCaptor.capture());
        assertEquals("192.0.2.0/24", auditCaptor.getValue().getCidr());
        assertEquals(TargetPolicyAuditAction.REMOVE, auditCaptor.getValue().getAction());
        assertEquals("admin-user", auditCaptor.getValue().getActor());
    }

    @Test
    void returnsNotFoundWhenRemovingAnUnknownCidr() {
        UUID id = UUID.randomUUID();
        when(allowedTargetCidrRepository.findByIdForUpdate(id)).thenReturn(Optional.empty());

        TargetPolicyException exception = assertThrows(
                TargetPolicyException.class,
                () -> service.removeCidr(id, "admin-user")
        );

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
        verify(allowedTargetCidrRepository, never()).delete(any(AllowedTargetCidr.class));
        verifyNoInteractions(targetPolicyAuditRepository);
    }

    @Test
    void refusesRemovalWhileAnyScanReservationIsActive() {
        UUID id = UUID.randomUUID();
        when(allowedTargetCidrRepository.findByIdForUpdate(id))
                .thenReturn(Optional.of(new AllowedTargetCidr("192.0.2.0/24", "admin")));
        when(allowedTargetCidrRepository.hasActiveScan()).thenReturn(true);

        TargetPolicyException exception = assertThrows(TargetPolicyException.class,
                () -> service.removeCidr(id, "admin"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        verify(allowedTargetCidrRepository, never()).delete(any(AllowedTargetCidr.class));
        verifyNoInteractions(targetPolicyAuditRepository);
    }

    @Test
    void rejectsAlreadyRegisteredNormalizedNetwork() {
        when(allowedTargetCidrRepository.existsByCidr("192.0.2.0/24"))
                .thenReturn(true);

        assertThrows(
                TargetPolicyException.class,
                () -> service.addCidr("192.0.2.15/24", "admin-user")
        );

        verify(allowedTargetCidrRepository, never())
                .saveAndFlush(any(AllowedTargetCidr.class));
        verify(targetPolicyAuditRepository, never()).save(any(TargetPolicyAudit.class));
    }
}
