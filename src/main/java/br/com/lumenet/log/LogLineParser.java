package br.com.lumenet.log;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Iterator;
import java.util.Map;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

@Component
public class LogLineParser {

    private static final int MAX_LINE_BYTES = 256 * 1024;
    private static final String[] REQUIRED_FIELDS = {
            "timestamp",
            "source_device",
            "action",
            "source_address",
            "destination_address",
            "destination_port",
            "protocol"
    };

    private final ObjectMapper objectMapper = new ObjectMapper(
            JsonFactory.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .build()
    ).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    public LogEvent parse(String rawLine) {
        if (rawLine == null) {
            throw new LogLineParsingException("A linha de log é obrigatória");
        }
        if (rawLine.length() > MAX_LINE_BYTES
                || rawLine.getBytes(StandardCharsets.UTF_8).length > MAX_LINE_BYTES) {
            throw new LogLineParsingException("A linha de log excede 256 KB");
        }

        JsonNode object;
        try {
            object = objectMapper.readTree(rawLine);
        } catch (JsonProcessingException exception) {
            throw new LogLineParsingException("A linha não contém um objeto JSON válido");
        }
        if (object == null || !object.isObject()) {
            throw new LogLineParsingException("A linha deve ser um objeto JSON");
        }
        if (containsControlCharacters(object)) {
            throw new LogLineParsingException("A linha contém caracteres de controle");
        }

        for (String field : REQUIRED_FIELDS) {
            if (!object.has(field) || object.get(field).isNull()) {
                throw new LogLineParsingException("O campo " + field + " é obrigatório");
            }
        }

        String timestamp = textValue(object, "timestamp");
        OffsetDateTime eventTime;
        try {
            eventTime = OffsetDateTime.parse(timestamp);
        } catch (DateTimeParseException exception) {
            throw new LogLineParsingException(
                    "O campo timestamp deve ser uma data e hora ISO 8601 com fuso horário"
            );
        }

        String sourceDevice = textValue(object, "source_device");
        if (sourceDevice.isBlank()) {
            throw new LogLineParsingException("O campo source_device não pode estar vazio");
        }

        LogAction action;
        try {
            action = LogAction.valueOf(textValue(object, "action"));
        } catch (IllegalArgumentException exception) {
            throw new LogLineParsingException("O campo action deve ser ALLOW, DENY ou DROP");
        }

        String sourceAddress = textValue(object, "source_address");
        if (!isIpAddress(sourceAddress)) {
            throw new LogLineParsingException("O campo source_address deve ser um endereço IP válido");
        }

        String destinationAddress = textValue(object, "destination_address");
        if (!isIpAddress(destinationAddress)) {
            throw new LogLineParsingException(
                    "O campo destination_address deve ser um endereço IP válido"
            );
        }

        JsonNode destinationPort = object.get("destination_port");
        if (!destinationPort.isIntegralNumber() || !destinationPort.canConvertToInt()
                || destinationPort.intValue() < 1 || destinationPort.intValue() > 65535) {
            throw new LogLineParsingException(
                    "O campo destination_port deve ser um inteiro entre 1 e 65535"
            );
        }

        LogProtocol protocol;
        try {
            protocol = LogProtocol.valueOf(textValue(object, "protocol"));
        } catch (IllegalArgumentException exception) {
            throw new LogLineParsingException("O campo protocol deve ser TCP, UDP ou ICMP");
        }

        return new LogEvent(
                eventTime.toInstant(),
                sourceDevice,
                action,
                sourceAddress,
                destinationAddress,
                destinationPort.intValue(),
                protocol,
                rawLine
        );
    }

    private String textValue(JsonNode object, String field) {
        JsonNode value = object.get(field);
        if (!value.isTextual()) {
            throw new LogLineParsingException("O campo " + field + " deve ser texto");
        }
        return value.textValue();
    }

    private boolean containsControlCharacters(JsonNode node) {
        if (node.isTextual()) {
            return node.textValue().chars().anyMatch(Character::isISOControl);
        }
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                if (field.getKey().chars().anyMatch(Character::isISOControl)
                        || containsControlCharacters(field.getValue())) {
                    return true;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode value : node) {
                if (containsControlCharacters(value)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isIpAddress(String address) {
        if (address.indexOf(':') >= 0) {
            if (!address.matches("[0-9a-fA-F:.]+")) {
                return false;
            }
            try {
                InetAddress parsed = InetAddress.getByName(address);
                return parsed instanceof Inet6Address
                        || (parsed instanceof Inet4Address && address.indexOf(':') >= 0);
            } catch (UnknownHostException exception) {
                return false;
            }
        }

        String[] octets = address.split("\\.", -1);
        if (octets.length != 4) {
            return false;
        }
        for (String octet : octets) {
            if (octet.isEmpty() || !octet.chars().allMatch(character -> character >= '0' && character <= '9')) {
                return false;
            }
            try {
                int value = Integer.parseInt(octet);
                if (value > 255) {
                    return false;
                }
            } catch (NumberFormatException exception) {
                return false;
            }
        }
        return true;
    }
}
