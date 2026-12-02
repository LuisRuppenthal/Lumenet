package br.com.lumenet.log;

import java.util.List;

public record LogIngestionResponse(int accepted, List<RejectedLogLine> rejected) {
}
