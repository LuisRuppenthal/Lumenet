package br.com.lumenet.log;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

@Entity
@Table(name = "log_event")
public class LogEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "received_at_utc", nullable = false)
    private Instant receivedAtUtc;

    @Column(name = "event_time_utc", nullable = false)
    private Instant eventTimeUtc;

    @Column(name = "source_host", nullable = false, length = 255)
    private String sourceHost;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 5)
    private LogAction action;

    @Column(name = "src_ip", nullable = false, length = 45)
    private String srcIp;

    @Column(name = "dst_ip", nullable = false, length = 45)
    private String dstIp;

    @Column(name = "dst_port", nullable = false)
    private Integer dstPort;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 4)
    private LogProtocol protocol;

    @Column(name = "raw_line", nullable = false, length = 262144)
    private String rawLine;

    protected LogEvent() {
    }

    public LogEvent(
            Instant eventTimeUtc,
            String sourceHost,
            LogAction action,
            String srcIp,
            String dstIp,
            Integer dstPort,
            LogProtocol protocol,
            String rawLine
    ) {
        this.eventTimeUtc = eventTimeUtc;
        this.sourceHost = sourceHost;
        this.action = action;
        this.srcIp = srcIp;
        this.dstIp = dstIp;
        this.dstPort = dstPort;
        this.protocol = protocol;
        this.rawLine = rawLine;
    }

    @PrePersist
    void initializeReceivedAtUtc() {
        if (receivedAtUtc == null) {
            receivedAtUtc = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public Instant getReceivedAtUtc() {
        return receivedAtUtc;
    }

    public Instant getEventTimeUtc() {
        return eventTimeUtc;
    }

    public String getSourceHost() {
        return sourceHost;
    }

    public LogAction getAction() {
        return action;
    }

    public String getSrcIp() {
        return srcIp;
    }

    public String getDstIp() {
        return dstIp;
    }

    public Integer getDstPort() {
        return dstPort;
    }

    public LogProtocol getProtocol() {
        return protocol;
    }

    public String getRawLine() {
        return rawLine;
    }
}
