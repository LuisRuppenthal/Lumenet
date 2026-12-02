package br.com.lumenet.device;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class DeviceValidator {

    private final Validator validator;
    private final AllowedTargetPolicy allowedTargetPolicy;

    public DeviceValidator(Validator validator) {
        this(validator, new AllowedTargetPolicy());
    }

    public DeviceValidator(Validator validator, AllowedTargetPolicy allowedTargetPolicy) {
        this.validator = validator;
        this.allowedTargetPolicy = allowedTargetPolicy;
    }

    @Autowired
    public DeviceValidator(Validator validator, Environment environment) {
        this.validator = validator;
        List<String> allowedCidrs = List.of(
                environment.getProperty("lumenet.targets.allowed-cidrs", "0.0.0.0/0,::/0")
                        .split(",")
        );
        boolean allowLoopback = Arrays.stream(environment.getActiveProfiles())
                .map(profile -> profile.toLowerCase())
                .anyMatch(profile -> profile.equals("dev") || profile.equals("development"));
        this.allowedTargetPolicy = new AllowedTargetPolicy(allowedCidrs, allowLoopback);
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
