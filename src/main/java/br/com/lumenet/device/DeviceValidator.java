package br.com.lumenet.device;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class DeviceValidator {

    private static final Pattern MAC_ADDRESS_PATTERN =
            Pattern.compile("^[0-9A-F]{2}(:[0-9A-F]{2}){5}$");

    private final Validator validator;
    private final AllowedTargetPolicy allowedTargetPolicy;

    public DeviceValidator(Validator validator) {
        this(validator, new AllowedTargetPolicy());
    }

    @Autowired
    public DeviceValidator(Validator validator, AllowedTargetPolicy allowedTargetPolicy) {
        this.validator = validator;
        this.allowedTargetPolicy = allowedTargetPolicy;
    }

    public DeviceValidationResult validate(Device device) {
        if (device == null) {
            Map<String, List<String>> fieldErrors = new LinkedHashMap<>();
            fieldErrors.put("device", List.of("O dispositivo é obrigatório"));
            return new DeviceValidationResult(fieldErrors);
        }

        Set<ConstraintViolation<Device>> violations = validator.validate(device);
        Map<String, List<String>> fieldErrors = new LinkedHashMap<>();
        for (ConstraintViolation<Device> violation : violations) {
            String field = violation.getPropertyPath().toString();
            fieldErrors.computeIfAbsent(field, ignored -> new ArrayList<>())
                    .add(violation.getMessage());
        }
        if (device.getMacAddresses().stream()
                .anyMatch(macAddress -> !MAC_ADDRESS_PATTERN.matcher(macAddress).matches())) {
            fieldErrors.computeIfAbsent("macAddresses", ignored -> new ArrayList<>())
                    .add("Cada MAC deve usar o formato AA:BB:CC:DD:EE:FF");
        }
        if (device.getCheckType() == CheckType.ICMP && device.getPort() != null) {
            fieldErrors.computeIfAbsent("port", ignored -> new ArrayList<>())
                    .add("A verificação ICMP não usa porta");
        } else if (device.getCheckType() != null
                && device.getCheckType() != CheckType.ICMP
                && device.getPort() == null) {
            fieldErrors.computeIfAbsent("port", ignored -> new ArrayList<>())
                    .add("A porta é obrigatória para verificações TCP e HTTP");
        }
        String targetRejection = allowedTargetPolicy.rejectionReason(device.getHost());
        if (targetRejection != null) {
            fieldErrors.computeIfAbsent("host", ignored -> new ArrayList<>())
                    .add(targetRejection);
        }
        return new DeviceValidationResult(fieldErrors);
    }

    public boolean isValid(Device device) {
        return validate(device).isValid();
    }

    public List<String> getInvalidFields(Device device) {
        return validate(device).getInvalidFields();
    }
}
