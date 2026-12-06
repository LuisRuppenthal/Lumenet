package br.com.lumenet.device;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TargetPolicyBootstrapServiceTest {

    private AllowedTargetCidrRepository allowedTargetCidrRepository;
    private TargetPolicyAuditRepository targetPolicyAuditRepository;
    private TargetPolicyBootstrapRepository targetPolicyBootstrapRepository;

    @BeforeEach
    void setUp() {
        allowedTargetCidrRepository = mock(AllowedTargetCidrRepository.class);
        targetPolicyAuditRepository = mock(TargetPolicyAuditRepository.class);
        targetPolicyBootstrapRepository = mock(TargetPolicyBootstrapRepository.class);
    }

    @Test
    void completesEmptyBootstrapWithoutAllowingAnyCidr() {
        TargetPolicyBootstrap bootstrap = new TargetPolicyBootstrap(1);
        when(targetPolicyBootstrapRepository.findByIdForUpdate(1))
                .thenReturn(Optional.of(bootstrap));
        TargetPolicyBootstrapService service = service("");

        service.run(null);

        assertTrue(bootstrap.isComplete());
        assertNotNull(bootstrap.getCompletedAtUtc());
        verify(targetPolicyBootstrapRepository).save(bootstrap);
        verify(allowedTargetCidrRepository, never()).save(any(AllowedTargetCidr.class));
        verify(targetPolicyAuditRepository, never()).save(any(TargetPolicyAudit.class));
    }

    @Test
    void importsNormalizedLegacyCidrsAndAuditsEachAsSystem() {
        TargetPolicyBootstrap bootstrap = new TargetPolicyBootstrap(1);
        when(targetPolicyBootstrapRepository.findByIdForUpdate(1))
                .thenReturn(Optional.of(bootstrap));
        TargetPolicyBootstrapService service = service(
                "192.0.2.15/24, 2001:db8:1::abcd/120"
        );

        service.run(null);

        ArgumentCaptor<AllowedTargetCidr> cidrs =
                ArgumentCaptor.forClass(AllowedTargetCidr.class);
        verify(allowedTargetCidrRepository, org.mockito.Mockito.times(2)).save(cidrs.capture());
        assertEquals(
                List.of("192.0.2.0/24", "2001:db8:1:0:0:0:0:ab00/120"),
                cidrs.getAllValues().stream().map(AllowedTargetCidr::getCidr).toList()
        );
        assertTrue(cidrs.getAllValues().stream()
                .allMatch(cidr -> "SYSTEM".equals(cidr.getCreatedBy())));

        ArgumentCaptor<TargetPolicyAudit> audits =
                ArgumentCaptor.forClass(TargetPolicyAudit.class);
        verify(targetPolicyAuditRepository, org.mockito.Mockito.times(2)).save(audits.capture());
        assertTrue(audits.getAllValues().stream().allMatch(audit ->
                audit.getAction() == TargetPolicyAuditAction.BOOTSTRAP
                        && "SYSTEM".equals(audit.getActor())
        ));
        assertTrue(bootstrap.isComplete());
    }

    @Test
    void rejectsInvalidLegacyListBeforePersistingAnyPartOfTheImport() {
        TargetPolicyBootstrap bootstrap = new TargetPolicyBootstrap(1);
        when(targetPolicyBootstrapRepository.findByIdForUpdate(1))
                .thenReturn(Optional.of(bootstrap));
        TargetPolicyBootstrapService service =
                service("192.0.2.0/24,not-a-cidr");

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> service.run(null)
        );

        assertTrue(exception.getMessage().contains("LUMENET_ALLOWED_TARGET_CIDRS"));
        assertFalse(bootstrap.isComplete());
        verify(allowedTargetCidrRepository, never()).save(any(AllowedTargetCidr.class));
        verify(targetPolicyAuditRepository, never()).save(any(TargetPolicyAudit.class));
        verify(targetPolicyBootstrapRepository, never()).save(any(TargetPolicyBootstrap.class));
    }

    @Test
    void doesNotImportLegacyCidrsAfterBootstrapWasCompleted() {
        TargetPolicyBootstrap bootstrap = new TargetPolicyBootstrap(1);
        bootstrap.complete(Instant.now());
        when(targetPolicyBootstrapRepository.findByIdForUpdate(1))
                .thenReturn(Optional.of(bootstrap));
        TargetPolicyBootstrapService service = service("192.0.2.0/24");

        service.run(null);

        verify(allowedTargetCidrRepository, never()).save(any(AllowedTargetCidr.class));
        verify(targetPolicyAuditRepository, never()).save(any(TargetPolicyAudit.class));
        verify(targetPolicyBootstrapRepository, never()).save(any(TargetPolicyBootstrap.class));
    }

    private TargetPolicyBootstrapService service(String legacyCidrs) {
        return new TargetPolicyBootstrapService(
                allowedTargetCidrRepository,
                targetPolicyAuditRepository,
                targetPolicyBootstrapRepository,
                legacyCidrs
        );
    }
}
