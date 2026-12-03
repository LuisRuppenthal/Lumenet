package br.com.lumenet.log;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LogService {

    private static final int MAX_BATCH_LINES = 500;
    private static final int MAX_BATCH_BYTES = 256 * 1024;
    private static final String OVERSIZED_BATCH_MESSAGE = "O lote de logs excede 256 KB";

    private final ObjectMapper objectMapper = new ObjectMapper(
            JsonFactory.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .build()
    ).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private final LogLineParser logLineParser;
    private final LogEventRepository logEventRepository;

    public LogService(
            LogLineParser logLineParser,
            LogEventRepository logEventRepository
    ) {
        this.logLineParser = logLineParser;
        this.logEventRepository = logEventRepository;
    }

    @Transactional
    public LogIngestionResponse ingest(byte[] requestBody) {
        if (requestBody == null || requestBody.length == 0) {
            throw badRequest("O corpo da requisição é obrigatório");
        }
        if (requestBody.length > MAX_BATCH_BYTES) {
            throw new LogIngestionException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    OVERSIZED_BATCH_MESSAGE
            );
        }

        JsonNode lines = readLines(requestBody);
        if (lines.size() > MAX_BATCH_LINES) {
            throw badRequest("O lote de logs não pode exceder 500 linhas");
        }

        List<LogEvent> accepted = new ArrayList<>();
        List<RejectedLogLine> rejected = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            try {
                String rawLine = objectMapper.writeValueAsString(lines.get(index));
                accepted.add(logLineParser.parse(rawLine));
            } catch (LogLineParsingException exception) {
                rejected.add(new RejectedLogLine(index + 1, exception.getMessage()));
            } catch (JsonProcessingException exception) {
                throw badRequest("Não foi possível ler uma linha do lote");
            }
        }

        if (!accepted.isEmpty()) {
            logEventRepository.saveAll(accepted);
        }
        return new LogIngestionResponse(accepted.size(), List.copyOf(rejected));
    }

    public LogIngestionResponse ingest(InputStream requestBody, long contentLength)
            throws IOException {
        if (contentLength > MAX_BATCH_BYTES) {
            throw payloadTooLarge();
        }

        byte[] boundedBody = requestBody.readNBytes(MAX_BATCH_BYTES + 1);
        if (boundedBody.length > MAX_BATCH_BYTES) {
            throw payloadTooLarge();
        }
        return ingest(boundedBody);
    }

    private JsonNode readLines(byte[] requestBody) {
        String body;
        try {
            body = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(requestBody))
                    .toString();
        } catch (CharacterCodingException exception) {
            throw badRequest("O corpo da requisição deve estar codificado em UTF-8");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (JsonProcessingException exception) {
            throw badRequest("O corpo da requisição deve conter JSON válido");
        }
        if (root == null || !root.isObject()
                || !root.has("lines") || !root.get("lines").isArray()) {
            throw badRequest("O campo lines deve ser uma lista de objetos JSON");
        }
        return root.get("lines");
    }

    private LogIngestionException badRequest(String message) {
        return new LogIngestionException(HttpStatus.BAD_REQUEST, message);
    }

    private LogIngestionException payloadTooLarge() {
        return new LogIngestionException(
                HttpStatus.PAYLOAD_TOO_LARGE,
                OVERSIZED_BATCH_MESSAGE
        );
    }
}
