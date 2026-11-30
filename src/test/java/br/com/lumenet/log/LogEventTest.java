package br.com.lumenet.log;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class LogEventTest {

    @Test
    void storesTheLogEventFieldsAndInitializesReceivedTime() {
        Instant eventTime = Instant.parse("2026-01-01T12:00:00Z");
        LogEvent event = new LogEvent(
                eventTime,
                "router-1",
                LogAction.DENY,
                "192.0.2.1",
                "198.51.100.1",
                443,
                LogProtocol.TCP,
                "{\"action\":\"DENY\"}"
        );

        event.initializeReceivedAtUtc();

        assertNotNull(event.getReceivedAtUtc());
        assertEquals(eventTime, event.getEventTimeUtc());
        assertEquals("router-1", event.getSourceHost());
        assertEquals(LogAction.DENY, event.getAction());
        assertEquals("192.0.2.1", event.getSrcIp());
        assertEquals("198.51.100.1", event.getDstIp());
        assertEquals(443, event.getDstPort());
        assertEquals(LogProtocol.TCP, event.getProtocol());
        assertEquals("{\"action\":\"DENY\"}", event.getRawLine());
    }
}
