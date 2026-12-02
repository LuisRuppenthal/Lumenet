package br.com.lumenet.log;

import java.time.Instant;
import java.util.UUID;

public record LogEventResponse(
        UUID id,
        Instant eventTimeUtc,
        String sourceHost,
        LogAction action,
        String srcIp,
        String dstIp,
        Integer dstPort,
        LogProtocol protocol
) {

    public static LogEventResponse from(LogEvent event) {
        return new LogEventResponse(
                event.getId(),
                event.getEventTimeUtc(),
                event.getSourceHost(),
                event.getAction(),
                event.getSrcIp(),
                event.getDstIp(),
                event.getDstPort(),
                event.getProtocol()
        );
    }
}
