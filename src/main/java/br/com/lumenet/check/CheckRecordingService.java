package br.com.lumenet.check;

import java.time.Instant;

import br.com.lumenet.agent.AgentSecurityException;
import br.com.lumenet.device.Device;
import br.com.lumenet.incident.IncidentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CheckRecordingService {

    private final CheckResultRepository checkResultRepository;
    private final IncidentService incidentService;

    public CheckRecordingService(
            CheckResultRepository checkResultRepository,
            IncidentService incidentService
    ) {
        this.checkResultRepository = checkResultRepository;
        this.incidentService = incidentService;
    }

    @Transactional
    public CheckResult record(Device device, Instant startedAt, TcpCheckOutcome outcome, Instant evaluatedAt) {
        IdentityAssessment identity = IdentityAssessment.assess(
                device.getMacAddresses(), null, null, evaluatedAt, null
        );
        CheckResult result = CheckResult.fromCheck(device, startedAt, outcome, identity);
        result = checkResultRepository.save(result);
        incidentService.processCheckOutcome(device.getId(), result.getOutcome());
        return result;
    }

    @Transactional
    public void applyIdentityEvidence(CheckResult result, IdentityEvidence evidence, Instant evaluatedAt) {
        if (result == null || evidence == null || evaluatedAt == null || result.getId() == null
                || !result.getId().equals(evidence.checkId())
                || result.getCheckedAddress() == null
                || !result.getCheckedAddress().equals(evidence.address())) {
            throw new AgentSecurityException("Evidência não corresponde à verificação");
        }
        IdentityAssessment identity = IdentityAssessment.assess(
                result.getDevice().getMacAddresses(), result.getId(), result.getCheckedAddress(),
                evaluatedAt, evidence
        );
        result.applyIdentityAssessment(identity);
        checkResultRepository.save(result);
        incidentService.processCheckOutcome(result.getDeviceId(), result.getOutcome());
    }
}
