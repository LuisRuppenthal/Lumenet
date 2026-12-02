package br.com.lumenet.log;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LogLineParserTest {

    private final LogLineParser parser = new LogLineParser();

    @Test
    void parsesAValidLogObject() {
        String rawLine = """
                {"timestamp":"2026-01-01T12:00:00-03:00","source_device":"router-1","action":"DENY","source_address":"192.0.2.1","destination_address":"2001:db8::1","destination_port":443,"protocol":"TCP"}
                """.strip();

        LogEvent event = parser.parse(rawLine);

        assertEquals(Instant.parse("2026-01-01T15:00:00Z"), event.getEventTimeUtc());
        assertEquals("router-1", event.getSourceHost());
        assertEquals(LogAction.DENY, event.getAction());
        assertEquals("192.0.2.1", event.getSrcIp());
        assertEquals("2001:db8::1", event.getDstIp());
        assertEquals(443, event.getDstPort());
        assertEquals(LogProtocol.TCP, event.getProtocol());
        assertEquals(rawLine, event.getRawLine());
    }

    @Test
    void rejectsObjectsWithMissingFields() {
        LogLineParsingException exception = assertThrows(
                LogLineParsingException.class,
                () -> parser.parse("""
                        {"timestamp":"2026-01-01T12:00:00Z","source_device":"router-1"}
                        """.strip())
        );

        assertEquals("O campo action é obrigatório", exception.getMessage());
    }

    @Test
    void rejectsAnUnknownAction() {
        LogLineParsingException exception = assertThrows(
                LogLineParsingException.class,
                () -> parser.parse(validJson().replace("\"DENY\"", "\"EXECUTE\""))
        );

        assertEquals("O campo action deve ser ALLOW, DENY ou DROP", exception.getMessage());
    }

    @Test
    void rejectsAnObjectLargerThan256Kilobytes() {
        String oversized = validJson().replace(
                "\"router-1\"",
                "\"" + "a".repeat(256 * 1024) + "\""
        );

        LogLineParsingException exception = assertThrows(
                LogLineParsingException.class,
                () -> parser.parse(oversized)
        );

        assertEquals("A linha de log excede 256 KB", exception.getMessage());
    }

    @Test
    void rejectsControlCharactersInTextValues() {
        String withControlCharacter = validJson().replace(
                "\"router-1\"",
                "\"router\\u0001-1\""
        );

        LogLineParsingException exception = assertThrows(
                LogLineParsingException.class,
                () -> parser.parse(withControlCharacter)
        );

        assertEquals("A linha contém caracteres de controle", exception.getMessage());
    }

    private String validJson() {
        return """
                {"timestamp":"2026-01-01T12:00:00Z","source_device":"router-1","action":"DENY","source_address":"192.0.2.1","destination_address":"198.51.100.1","destination_port":443,"protocol":"TCP"}
                """.strip();
    }
}
