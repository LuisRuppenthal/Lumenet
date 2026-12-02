package br.com.lumenet.check;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import br.com.lumenet.device.DeviceRepository;
import br.com.lumenet.query.QueryValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class CheckHistoryServiceTest {

    @Mock
    private DeviceRepository deviceRepository;

    @Mock
    private CheckResultRepository checkResultRepository;

    @Test
    void rejectsPageSizesAboveOneThousandBeforeQuerying() {
        CheckHistoryService service = new CheckHistoryService(
                deviceRepository,
                checkResultRepository
        );

        assertThrows(
                QueryValidationException.class,
                () -> service.list(
                        Objects.requireNonNull(UUID.randomUUID()),
                        Instant.parse("2026-01-01T00:00:00Z"),
                        Instant.parse("2026-01-02T00:00:00Z"),
                        0,
                        1001
                )
        );
        verifyNoInteractions(deviceRepository, checkResultRepository);
    }

    @Test
    void rejectsReversedDateRangeBeforeQuerying() {
        CheckHistoryService service = new CheckHistoryService(
                deviceRepository,
                checkResultRepository
        );

        assertThrows(
                QueryValidationException.class,
                () -> service.list(
                        Objects.requireNonNull(UUID.randomUUID()),
                        Instant.parse("2026-01-02T00:00:00Z"),
                        Instant.parse("2026-01-01T00:00:00Z"),
                        0,
                        100
                )
        );
        verifyNoInteractions(deviceRepository, checkResultRepository);
    }
}
