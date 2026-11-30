package br.com.lumenet.device;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import org.springframework.stereotype.Component;

@Component
public class DeviceValidator {

    private final Validator validator;

    public DeviceValidator(Validator validator) {
        this.validator = validator;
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
        return new DeviceValidationResult(fieldErrors);
    }

    public boolean isValid(Device device) {
        return validate(device).isValid();
    }

    public List<String> getInvalidFields(Device device) {
        return validate(device).getInvalidFields();
    }
}
