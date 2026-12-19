package br.com.lumenet.agent.windows.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import br.com.lumenet.agent.AgentBindingService;
import br.com.lumenet.agent.AgentScanCoordinator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Teste ativo opt-in. Exige autorização prévia e mantém a política bloqueada e
 * a reserva ocupada até o término real da operação, mesmo após o timeout.
 */
@EnabledIfSystemProperty(named = "lumenet.test.npcap.active", matches = "true")
class NpcapControlledWindowsTest {
    @Test
    void verifiesDatabaseConnectionWithoutSending() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource());
        assertEquals(requireEnvironment("LUMENET_TEST_DB_IDENTIFIER"),
                jdbc.queryForObject("SELECT system_identifier::text FROM pg_control_system()", String.class),
                "O banco conectado não é o banco autorizado");
    }

    @Test
    void observesOneAuthorizedLocalTarget() throws Exception {
        Inet4Address source = literal("lumenet.test.npcap.source");
        Inet4Address target = literal("lumenet.test.npcap.target");
        String expectedMac = requireEnvironment("LUMENET_TEST_EXPECTED_MAC")
                .replace('-', ':').toUpperCase(Locale.ROOT);
        assertTrue(expectedMac.matches("[0-9A-F]{2}(:[0-9A-F]{2}){5}"));

        NetworkInterface network = NetworkInterface.getByInetAddress(source);
        assertNotNull(network, "IPv4 de origem não pertence a uma interface local");
        assertTrue(network.isUp(), "Interface local inativa");
        byte[] hardware = network.getHardwareAddress();
        assertNotNull(hardware, "Interface local sem MAC");
        InterfaceAddress address = network.getInterfaceAddresses().stream()
                .filter(item -> source.equals(item.getAddress())).findFirst().orElseThrow();

        NpcapNative nativeApi = NpcapNative.load();
        var adapter = NpcapNative.selectAdapter(nativeApi.adapters(), source);
        var dataSource = dataSource();
        var jdbc = new JdbcTemplate(dataSource);
        var manager = new DataSourceTransactionManager(dataSource);
        var policyTransaction = new TransactionTemplate(manager);
        var coordinationTransaction = new TransactionTemplate(manager);
        coordinationTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        var coordinator = new AgentScanCoordinator(jdbc);
        UUID commandId = UUID.randomUUID();
        var trace = new NativeTrace();

        policyTransaction.executeWithoutResult(status -> {
            assertEquals(requireEnvironment("LUMENET_TEST_DB_IDENTIFIER"),
                    jdbc.queryForObject("SELECT system_identifier::text FROM pg_control_system()", String.class),
                    "O banco conectado não é o banco autorizado");
            List<String> policy = jdbc.queryForList("SELECT cidr FROM allowed_target_cidr FOR SHARE", String.class);
            Instant now = Instant.now();
            var command = new WindowsScan.Command(commandId, AgentBindingService.DEFAULT_SITE, UUID.randomUUID(),
                    target.getHostAddress() + "/32", now, now.plusSeconds(30));
            var local = new WindowsScan.LocalNetwork(network.getIndex(), true, source.getHostAddress(),
                    address.getNetworkPrefixLength());
            var plan = WindowsScan.plan(command, policy, List.of(local), now);
            assertEquals(1, plan.targets().size(), "Alvo fora da política ou da rede diretamente conectada");

            coordinationTransaction.executeWithoutResult(ignored ->
                    coordinator.reserve(AgentBindingService.DEFAULT_SITE, commandId));
            ProbeAttempt<Optional<NpcapProbe.Candidate>> attempt = null;
            try {
                attempt = ProbeAttempt.start(control -> {
                    NetworkInterface current = NetworkInterface.getByIndex(network.getIndex());
                    if (current == null || !current.isUp()
                            || current.getInterfaceAddresses().stream()
                            .noneMatch(item -> source.equals(item.getAddress())
                                    && item.getNetworkPrefixLength() == address.getNetworkPrefixLength())
                            || !java.util.Arrays.equals(hardware, current.getHardwareAddress())) {
                        throw new IllegalStateException("Interface local mudou antes da sonda");
                    }
                    return NpcapProbe.observe(() -> trace.open(nativeApi, adapter, target), control,
                            network.getIndex(), source, target, hardware);
                });
                ProbeAttempt.Result<Optional<NpcapProbe.Candidate>> result = attempt.await();
                waitForNativeCompletion(attempt);
                var lateFailure = attempt.completedFailure();
                if (lateFailure.isPresent()) {
                    throw new IllegalStateException("Falha na operação Npcap", lateFailure.orElseThrow());
                }
                assertEquals(ProbeAttempt.Status.COMPLETED, result.status(),
                        "A sonda não concluiu dentro do orçamento");
                var candidate = result.value().orElseThrow(() -> new AssertionError("Nenhuma resposta ARP válida"));
                assertEquals(expectedMac, candidate.macAddress(), "MAC observado difere do esperado");
                assertEquals(target, candidate.target());
                assertEquals(network.getIndex(), candidate.interfaceIndex());
                System.out.println("Resposta ICMP com desafio observada dentro do orçamento; "
                        + "sem confirmação de identidade.");
            } catch (InterruptedException exception) {
                if (attempt != null) {
                    attempt.cancel();
                }
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Validação interrompida", exception);
            } finally {
                if (attempt != null) {
                    waitForNativeCompletion(attempt);
                }
                trace.report();
                coordinationTransaction.executeWithoutResult(ignored ->
                        coordinator.finish(AgentBindingService.DEFAULT_SITE, commandId));
            }
        });
    }

    private static void waitForNativeCompletion(ProbeAttempt<?> attempt) {
        boolean interrupted = false;
        while (attempt.isActive()) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException exception) {
                interrupted = true;
                attempt.cancel();
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static Inet4Address literal(String property) {
        String value = System.getProperty(property);
        assertNotNull(value, "IPv4 de teste não informado");
        assertTrue(value.matches("[0-9]+(\\.[0-9]+){3}"), "IPv4 de teste inválido");
        InetAddress address = InetAddress.ofLiteral(value);
        assertTrue(address instanceof Inet4Address, "É necessário informar IPv4");
        return (Inet4Address) address;
    }

    private static String requireEnvironment(String name) {
        String value = System.getenv(name);
        assertNotNull(value, "Variável de ambiente necessária não informada: " + name);
        assertFalse(value.isBlank(), "Variável de ambiente necessária vazia: " + name);
        return value;
    }

    private static DriverManagerDataSource dataSource() {
        int port = Integer.parseInt(System.getProperty("lumenet.test.db.port", "0"));
        assertTrue(port >= 1 && port <= 65535, "Porta do banco de teste inválida");
        return new DriverManagerDataSource(
                "jdbc:postgresql://127.0.0.1:" + port + "/lumenet?sslmode=disable", "lumenet",
                requireEnvironment("LUMENET_TEST_DB_PASSWORD"));
    }

    private static final class NativeTrace {
        private final AtomicLong openNanos = new AtomicLong(-1);
        private final AtomicLong sendNanos = new AtomicLong(-1);
        private final AtomicLong challengeNanos = new AtomicLong(-1);
        private final AtomicLong closeNanos = new AtomicLong(-1);
        private final AtomicInteger reads = new AtomicInteger();

        NpcapProbe.Capture open(NpcapNative api, NpcapNative.Adapter adapter, Inet4Address target)
                throws IOException {
            long start = System.nanoTime();
            NpcapProbe.Capture capture = api.open(adapter, target);
            openNanos.set(System.nanoTime() - start);
            return new NpcapProbe.Capture() {
                @Override
                public void sendRequest(byte[] mac, Inet4Address local) throws IOException {
                    long sentAt = System.nanoTime();
                    capture.sendRequest(mac, local);
                    sendNanos.set(System.nanoTime() - sentAt);
                }

                @Override
                public void sendEchoRequest(byte[] localMac, byte[] targetMac, Inet4Address local,
                                            byte[] challenge) throws IOException {
                    long sentAt = System.nanoTime();
                    capture.sendEchoRequest(localMac, targetMac, local, challenge);
                    challengeNanos.set(System.nanoTime() - sentAt);
                }

                @Override
                public Optional<NpcapNative.CapturedFrame> next() throws IOException {
                    reads.incrementAndGet();
                    return capture.next();
                }

                @Override
                public void close() throws IOException {
                    long closedAt = System.nanoTime();
                    capture.close();
                    closeNanos.set(System.nanoTime() - closedAt);
                }
            };
        }

        void report() {
            System.out.printf("Etapas Npcap (ms; -1 = não concluída): abertura=%d, ARP=%d, desafio ICMP=%d, "
                            + "leituras=%d, fechamento=%d%n",
                    millis(openNanos.get()), millis(sendNanos.get()), millis(challengeNanos.get()),
                    reads.get(), millis(closeNanos.get()));
        }

        private static long millis(long nanos) {
            return nanos < 0 ? -1 : TimeUnit.NANOSECONDS.toMillis(nanos);
        }
    }
}
