package br.com.lumenet.check;

import java.time.Instant;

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
    public void record(Device device, Instant startedAt, TcpCheckOutcome outcome, Instant evaluatedAt) {
        IdentityAssessment identity = IdentityAssessment.assess(
                device.getMacAddresses(), null, null, evaluatedAt, null
        );
        CheckResult result = CheckResult.fromCheck(device, startedAt, outcome, identity);
        checkResultRepository.save(result);
        incidentService.processCheckOutcome(device.getId(), result.getOutcome());
    }
}
