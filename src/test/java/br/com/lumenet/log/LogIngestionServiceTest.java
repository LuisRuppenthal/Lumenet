package br.com.lumenet.log;

import java.nio.charset.StandardCharsets;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class LogIngestionServiceTest {

    private final LogEventRepository repository = mock(LogEventRepository.class);
    private final LogService service =
            new LogService(new LogLineParser(), repository);

    @SuppressWarnings("null")
    @Test
    void acceptsValidLinesAndReturnsInvalidLinesWithTheirNumbersAndReasons() {
        byte[] body = """
                {"lines":[
                  {"timestamp":"2026-01-01T12:00:00Z","source_device":"router-1","action":"DENY","source_address":"192.0.2.1","destination_address":"198.51.100.1","destination_port":443,"protocol":"TCP"},
                  {"timestamp":"2026-01-01T12:00:00Z","source_device":"router-2","action":"EXECUTE","source_address":"192.0.2.2","destination_address":"198.51.100.2","destination_port":443,"protocol":"TCP"},
                  {"timestamp":"2026-01-01T12:00:00Z","source_device":"router-3","action":"ALLOW","source_address":"192.0.2.3","destination_address":"198.51.100.3","destination_port":80,"protocol":"UDP"}
                ]}
                """.getBytes(StandardCharsets.UTF_8);

        LogIngestionResponse response = service.ingest(body);

        assertEquals(2, response.accepted());
        assertEquals(List.of(new RejectedLogLine(
                2,
                "O campo action deve ser ALLOW, DENY ou DROP"
        )), response.rejected());
        verify(repository).saveAll(org.mockito.ArgumentMatchers.argThat(events -> {
            var iterator = events.iterator();
            return iterator.hasNext()
                    && "router-1".equals(iterator.next().getSourceHost())
                    && iterator.hasNext()
                    && "router-3".equals(iterator.next().getSourceHost())
                    && !iterator.hasNext();
        }));
    }

    @Test
    void rejectsBatchesWithMoreThan500Lines() {
        byte[] body = """
                {"lines":[%s]}
                """.formatted((validLine() + ",").repeat(500) + validLine())
                .getBytes(StandardCharsets.UTF_8);

        LogIngestionException exception = assertThrows(
                LogIngestionException.class,
                () -> service.ingest(body)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("O lote de logs não pode exceder 500 linhas", exception.getMessage());
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsBatchesLargerThan256Kilobytes() {
        byte[] body = (" ".repeat(256 * 1024 + 1)).getBytes(StandardCharsets.UTF_8);

        LogIngestionException exception = assertThrows(
                LogIngestionException.class,
                () -> service.ingest(body)
        );

        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, exception.getStatus());
        verifyNoInteractions(repository);
    }

    @Test
    void readsAtMostOneByteBeyondTheBatchLimitForUnknownContentLength() {
        CountingInputStream body = new CountingInputStream(
                new byte[256 * 1024 + 100]
        );

        LogIngestionException exception = assertThrows(
                LogIngestionException.class,
                () -> service.ingest(body, -1)
        );

        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, exception.getStatus());
        assertEquals(256 * 1024 + 1, body.bytesRead());
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMalformedBatchJson() {
        LogIngestionException exception = assertThrows(
                LogIngestionException.class,
                () -> service.ingest("{\"lines\": [}".getBytes(StandardCharsets.UTF_8))
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        verifyNoInteractions(repository);
    }

    private String validLine() {
        return """
                {"timestamp":"2026-01-01T12:00:00Z","source_device":"router-1","action":"DENY","source_address":"192.0.2.1","destination_address":"198.51.100.1","destination_port":443,"protocol":"TCP"}
                """.strip();
    }

    private static final class CountingInputStream extends InputStream {

        private final ByteArrayInputStream delegate;
        private int bytesRead;

        private CountingInputStream(byte[] content) {
            delegate = new ByteArrayInputStream(content);
        }

        @Override
        public int read() {
            int value = delegate.read();
            if (value != -1) {
                bytesRead++;
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
            int count = delegate.read(buffer, offset, length);
            if (count > 0) {
                bytesRead += count;
            }
            return count;
        }

        private int bytesRead() {
            return bytesRead;
        }
    }
}
