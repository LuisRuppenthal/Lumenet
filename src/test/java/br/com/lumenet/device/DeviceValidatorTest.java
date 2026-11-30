package br.com.lumenet.device;

import java.util.Set;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceValidatorTest {

    private ValidatorFactory validatorFactory;
    private DeviceValidator validator;

    @BeforeEach
    void setUp() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        Validator jakartaValidator = validatorFactory.getValidator();
        validator = new DeviceValidator(jakartaValidator);
    }

    @AfterEach
    void tearDown() {
        validatorFactory.close();
    }

    @Test
    void rejectsEmptyAddressAndOutOfRangePortIntervalAndTimeoutAndListsAllFields() {
        Device device = new Device(
                "Roteador principal",
                " ",
                DeviceType.ROUTER,
                CheckType.TCP,
                0,
                null,
                null,
                9,
                99
        );

        DeviceValidationResult result = validator.validate(device);

        assertFalse(result.isValid());
        assertEquals(Set.of("host", "intervalSeconds", "port", "timeoutMs"),
                Set.copyOf(result.getInvalidFields()));
        assertTrue(result.getFieldErrors().containsKey("host"));
        assertTrue(result.getFieldErrors().containsKey("port"));
        assertTrue(result.getFieldErrors().containsKey("intervalSeconds"));
        assertTrue(result.getFieldErrors().containsKey("timeoutMs"));
    }

    @Test
    void acceptsValidDeviceFields() {
        Device device = new Device(
                "Roteador principal",
                "192.0.2.10",
                DeviceType.ROUTER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                100
        );

        assertTrue(validator.isValid(device));
        assertTrue(validator.validate(device).getInvalidFields().isEmpty());
    }

    @Test
    void rejectsTimeoutAboveMaximumAndPortAboveMaximum() {
        Device device = new Device(
                "Site público",
                "203.0.113.20",
                DeviceType.SITE,
                CheckType.HTTP,
                65536,
                "/health",
                200,
                30,
                10001
        );

        DeviceValidationResult result = validator.validate(device);

        assertFalse(result.isValid());
        assertTrue(result.getInvalidFields().contains("port"));
        assertTrue(result.getInvalidFields().contains("timeoutMs"));
    }
}
