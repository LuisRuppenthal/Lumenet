package br.com.lumenet.incident;

import br.com.lumenet.query.QueryValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class IncidentQueryServiceTest {

    @Mock
    private IncidentRepository incidentRepository;

    @Test
    void rejectsPageSizesAboveOneThousandBeforeQuerying() {
        IncidentQueryService service = new IncidentQueryService(incidentRepository);

        assertThrows(
                QueryValidationException.class,
                () -> service.list(IncidentStatus.OPEN, 0, 1001)
        );
        verifyNoInteractions(incidentRepository);
    }

    @Test
    void rejectsMissingStatusBeforeQuerying() {
        IncidentQueryService service = new IncidentQueryService(incidentRepository);

        assertThrows(
                QueryValidationException.class,
                () -> service.list(null, 0, 100)
        );
        verifyNoInteractions(incidentRepository);
    }
}
