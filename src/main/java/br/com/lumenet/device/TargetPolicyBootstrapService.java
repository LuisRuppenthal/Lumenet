package br.com.lumenet.device;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TargetPolicyBootstrapService implements ApplicationRunner {

    private static final Integer BOOTSTRAP_ID = 1;
    private static final String SYSTEM_ACTOR = "SYSTEM";

    private final AllowedTargetCidrRepository allowedTargetCidrRepository;
    private final TargetPolicyAuditRepository targetPolicyAuditRepository;
    private final TargetPolicyBootstrapRepository targetPolicyBootstrapRepository;
    private final String legacyCidrs;

    public TargetPolicyBootstrapService(
            AllowedTargetCidrRepository allowedTargetCidrRepository,
            TargetPolicyAuditRepository targetPolicyAuditRepository,
            TargetPolicyBootstrapRepository targetPolicyBootstrapRepository,
            @Value("${lumenet.targets.allowed-cidrs:}") String legacyCidrs
    ) {
        this.allowedTargetCidrRepository = allowedTargetCidrRepository;
        this.targetPolicyAuditRepository = targetPolicyAuditRepository;
        this.targetPolicyBootstrapRepository = targetPolicyBootstrapRepository;
        this.legacyCidrs = legacyCidrs;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        TargetPolicyBootstrap bootstrap = targetPolicyBootstrapRepository
                .findByIdForUpdate(BOOTSTRAP_ID)
                .orElseThrow(() -> new IllegalStateException(
                        "A marca de bootstrap da política de alvos não foi criada pela migração"
                ));
        if (bootstrap.isComplete()) {
            return;
        }

        List<String> normalizedCidrs = normalizeLegacyCidrs(legacyCidrs);
        for (String cidr : normalizedCidrs) {
            allowedTargetCidrRepository.save(new AllowedTargetCidr(cidr, SYSTEM_ACTOR));
            targetPolicyAuditRepository.save(new TargetPolicyAudit(
                    cidr,
                    TargetPolicyAuditAction.BOOTSTRAP,
                    SYSTEM_ACTOR
            ));
        }
        bootstrap.complete(Instant.now());
        targetPolicyBootstrapRepository.save(bootstrap);
    }

    private static List<String> normalizeLegacyCidrs(String configuredCidrs) {
        if (configuredCidrs == null || configuredCidrs.isBlank()) {
            return List.of();
        }

        String[] entries = configuredCidrs.split(",", -1);
        Set<String> normalizedCidrs = new LinkedHashSet<>();
        for (int index = 0; index < entries.length; index++) {
            String entry = entries[index].trim();
            CidrRange cidr = CidrRange.parseLiteral(entry);
            if (cidr == null) {
                throw new IllegalStateException(
                        "CIDR legado inválido na configuração LUMENET_ALLOWED_TARGET_CIDRS"
                                + " (posição " + (index + 1) + ")"
                );
            }
            normalizedCidrs.add(cidr.normalizedCidr());
        }
        return new ArrayList<>(normalizedCidrs);
    }
}
