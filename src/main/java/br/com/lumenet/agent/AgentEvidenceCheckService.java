package br.com.lumenet.agent;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import br.com.lumenet.agent.windows.WindowsAgentStatus;
import br.com.lumenet.agent.windows.WindowsNetworkInterfaces;
import br.com.lumenet.check.CheckOutcome;
import br.com.lumenet.check.CheckRecordingService;
import br.com.lumenet.check.CheckResult;
import br.com.lumenet.check.CheckResultRepository;
import br.com.lumenet.check.Connectivity;
import br.com.lumenet.check.IdentityEvidence;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AgentEvidenceCheckService {
    private static final Duration MAX_CHECK_AGE = Duration.ofSeconds(30);
    private static final String EVIDENCE_SOURCE = "windows-agent";

    private final AgentBindingService bindings;
    private final AgentStatusService status;
    private final CheckResultRepository checks;
    private final CheckRecordingService recording;
    private final Clock clock;

    @Autowired
    public AgentEvidenceCheckService(AgentBindingService bindings, AgentStatusService status,
                                     CheckResultRepository checks, CheckRecordingService recording) {
        this(bindings, status, checks, recording, Clock.systemUTC());
    }

    AgentEvidenceCheckService(AgentBindingService bindings, AgentStatusService status,
                              CheckResultRepository checks, CheckRecordingService recording, Clock clock) {
        this.bindings = bindings;
        this.status = status;
        this.checks = checks;
        this.recording = recording;
        this.clock = clock;
    }

    @Transactional
    public AgentEvidenceEnvelope.Issued issue(UUID agentId, UUID checkId) {
        CheckResult check = checks.findById(checkId).orElseThrow(AgentEvidenceCheckService::invalid);
        Instant now = clock.instant();
        if (check.getCheckedAddress() == null || check.getOutcome() != CheckOutcome.INDETERMINATE
                || check.getConnectivity() == Connectivity.NOT_CHECKED
                || check.getCheckedAtUtc().isAfter(now)
                || Duration.between(check.getCheckedAtUtc(), now).compareTo(MAX_CHECK_AGE) > 0) {
            throw invalid();
        }

        AgentStatusService.Status current = status.status(agentId, AgentBindingService.DEFAULT_SITE);
        if (!current.available()) {
            throw invalid();
        }
        connectedInterface(current.currentInventory(), check.getCheckedAddress(), null, null);
        String targetCidr = check.getCheckedAddress() + "/32";
        return bindings.issueEvidenceCommand(agentId, AgentBindingService.DEFAULT_SITE, checkId,
                check.getCheckedAddress(), targetCidr);
    }

    @Transactional
    public void accept(String credential, AgentEvidenceEnvelope.Received received) {
        bindings.acceptEvidence(credential, received, validated -> {
            CheckResult check = checks.findById(received.checkId()).orElseThrow(AgentEvidenceCheckService::invalid);
            if (!check.getId().equals(received.checkId())
                    || !received.address().equals(check.getCheckedAddress())
                    || check.getOutcome() != CheckOutcome.INDETERMINATE
                    || check.getConnectivity() == Connectivity.NOT_CHECKED) {
                throw invalid();
            }

            AgentStatusService.Status current = status.status(received.agentId(), received.siteId());
            if (!current.available()) {
                throw invalid();
            }
            connectedInterface(current.currentInventory(), received.address(),
                    received.interfaceIndex(), received.localAddress(), received.networkInterface());

            IdentityEvidence evidence = new IdentityEvidence(received.checkId(), received.address(),
                    received.macAddress(), received.networkInterface(), EVIDENCE_SOURCE,
                    validated.issuedAt(), validated.maximumAge());
            recording.applyIdentityEvidence(check, evidence, validated.validatedAt());
        });
    }

    private static WindowsNetworkInterfaces.LocalInterface connectedInterface(
            WindowsAgentStatus.Report report, String target, Integer expectedIndex, String expectedLocalAddress) {
        return connectedInterface(report, target, expectedIndex, expectedLocalAddress, null);
    }

    private static WindowsNetworkInterfaces.LocalInterface connectedInterface(
            WindowsAgentStatus.Report report, String target, Integer expectedIndex, String expectedLocalAddress,
            String expectedName) {
        if (report == null) {
            throw invalid();
        }
        List<WindowsNetworkInterfaces.LocalInterface> matches = report.interfaces().stream()
                .filter(network -> network.up() && network.index() > 0
                        && (expectedIndex == null || network.index() == expectedIndex)
                        && (expectedName == null || expectedName.equals(network.name())))
                .filter(network -> network.ipv4Addresses().stream().anyMatch(address ->
                        (expectedLocalAddress == null || expectedLocalAddress.equals(address.address()))
                                && AgentEvidenceEnvelope.directlyConnected(target, address.address(),
                                address.prefixLength())))
                .toList();
        if (matches.size() != 1) {
            throw invalid();
        }
        return matches.getFirst();
    }

    private static AgentSecurityException invalid() {
        return new AgentSecurityException("Evidência ou verificação inválida, expirada ou não autorizada");
    }
}
