package br.com.lumenet.device;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeviceValidatorTest {

    private ValidatorFactory validatorFactory;
    private Validator jakartaValidator;
    private DeviceValidator validator;

    @BeforeEach
    void setUp() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        jakartaValidator = validatorFactory.getValidator();
        validator = new DeviceValidator(
                jakartaValidator,
                new AllowedTargetPolicy(
                        List.of("192.0.2.0/24", "203.0.113.0/24"),
                        false
                )
        );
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
    void rejectsMalformedMacAlias() {
        Device device = Device.withMacAddresses(
                "Workstation",
                "192.0.2.10",
                List.of("AA:BB:CC:DD:EE:GG"),
                DeviceType.COMPUTER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );

        assertTrue(validator.validate(device).getInvalidFields().contains("macAddresses"));
    }

    @Test
    void acceptsIcmpDeviceWithoutPortAndRequiresPortForTcp() {
        Device icmpDevice = new Device(
                "TV",
                "192.0.2.10",
                DeviceType.TV,
                CheckType.ICMP,
                null,
                null,
                null,
                60,
                3000
        );
        Device tcpDeviceWithoutPort = new Device(
                "Computador",
                "192.0.2.11",
                DeviceType.COMPUTER,
                CheckType.TCP,
                null,
                null,
                null,
                60,
                3000
        );

        assertTrue(validator.isValid(icmpDevice));
        assertTrue(validator.validate(tcpDeviceWithoutPort)
                .getInvalidFields().contains("port"));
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

    @Test
    void rejectsCloudMetadataAndLinkLocalAddresses() {
        Device metadataDevice = new Device(
                "Metadados",
                "169.254.169.254",
                DeviceType.SERVER,
                CheckType.HTTP,
                80,
                null,
                200,
                10,
                1000
        );
        Device linkLocalDevice = new Device(
                "Rede local",
                "169.254.20.10",
                DeviceType.SERVER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );

        assertFalse(validator.validate(metadataDevice).isValid());
        assertFalse(validator.validate(linkLocalDevice).isValid());
    }

    @Test
    void rejectsAwsIpv6MetadataAddressEvenWhenAllIpv6TargetsAreConfigured() {
        AllowedTargetPolicy policy =
                new AllowedTargetPolicy(List.of("::/0"), false);

        assertFalse(policy.isAllowed("fd00:ec2::254"));
    }

    @Test
    void rejectsLoopbackOutsideDevelopmentProfile() {
        Device device = new Device(
                "Loopback",
                "127.0.0.1",
                DeviceType.SERVER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );

        DeviceValidationResult result = validator.validate(device);

        assertFalse(result.isValid());
        assertTrue(result.getFieldErrors().get("host").stream()
                .anyMatch(message -> message.contains("desenvolvimento")));
    }

    @Test
    void allowsLoopbackWhenDevelopmentPolicyIsEnabled() {
        AllowedTargetPolicy developmentPolicy =
                new AllowedTargetPolicy(List.of("127.0.0.0/8"), true);
        DeviceValidator developmentValidator =
                new DeviceValidator(jakartaValidator, developmentPolicy);
        Device device = new Device(
                "Loopback",
                "127.0.0.1",
                DeviceType.SERVER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );

        assertTrue(developmentValidator.isValid(device));
    }

    @Test
    void defaultTargetPolicyDeniesTargetsUntilCidrsAreConfigured() {
        assertFalse(new AllowedTargetPolicy().isAllowed("192.0.2.10"));
    }

    @Test
    void rejectsDeviceAfterItsPersistedTargetCidrIsRemoved() {
        AllowedTargetCidrRepository repository = mock(AllowedTargetCidrRepository.class);
        AtomicReference<List<AllowedTargetCidr>> persistedCidrs = new AtomicReference<>(
                List.of(new AllowedTargetCidr("192.0.2.0/24", "ADMIN"))
        );
        when(repository.findAll()).thenAnswer(ignored -> persistedCidrs.get());
        DeviceValidator persistedValidator = new DeviceValidator(
                jakartaValidator,
                new AllowedTargetPolicy(repository, false)
        );
        Device device = new Device(
                "Servidor",
                "192.0.2.10",
                DeviceType.SERVER,
                CheckType.TCP,
                443,
                null,
                null,
                10,
                1000
        );

        assertTrue(persistedValidator.isValid(device));
        persistedCidrs.set(List.of());

        assertFalse(persistedValidator.isValid(device));
    }
}
