package br.com.lumenet.log;

import java.time.Instant;

import br.com.lumenet.query.QueryValidationException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class LogQueryServiceTest {

    private final LogEventRepository logEventRepository = mock(LogEventRepository.class);
    private final LogQueryService logQueryService = new LogQueryService(logEventRepository);

    @Test
    void rejectsReversedPeriod() {
        assertThrows(
                QueryValidationException.class,
                () -> logQueryService.list(
                        null,
                        null,
                        null,
                        Instant.parse("2026-01-02T00:00:00Z"),
                        Instant.parse("2026-01-01T00:00:00Z"),
                        0,
                        100
                )
        );
        verifyNoInteractions(logEventRepository);
    }

    @Test
    void rejectsInvalidDestinationPort() {
        assertThrows(
                QueryValidationException.class,
                () -> logQueryService.list(null, null, 0, null, null, 0, 100)
        );
        verifyNoInteractions(logEventRepository);
    }

    @Test
    void rejectsEmptySourceFilter() {
        assertThrows(
                QueryValidationException.class,
                () -> logQueryService.list(" ", null, null, null, null, 0, 100)
        );
        verifyNoInteractions(logEventRepository);
    }

    @Test
    void rejectsInvalidPageAndPageSize() {
        assertThrows(
                QueryValidationException.class,
                () -> logQueryService.list(null, null, null, null, null, -1, 100)
        );
        assertThrows(
                QueryValidationException.class,
                () -> logQueryService.list(null, null, null, null, null, 0, 1001)
        );
        verifyNoInteractions(logEventRepository);
    }
}
