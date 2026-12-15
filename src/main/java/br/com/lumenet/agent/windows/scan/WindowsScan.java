package br.com.lumenet.agent.windows.scan;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Planejamento sem E/S de rede. Os parâmetros devem vir de fontes autenticadas
 * e atuais; este componente não autentica comandos nem mantém a política.
 */
public final class WindowsScan {
    public static final int MAX_ADDRESSES = 256;
    public static final Duration MAX_DURATION = Duration.ofSeconds(5);
    public static final int MAX_CONCURRENT_PROBES = 32;
    public static final Duration MAX_PROBE_DURATION = Duration.ofMillis(250);
    public static final Duration MIN_SITE_INTERVAL = Duration.ofMinutes(1);

    private WindowsScan() {
    }

    public record Command(UUID commandId, UUID siteId, UUID agentId, String cidr,
                          Instant issuedAt, Instant expiresAt) {
        public Command {
            Objects.requireNonNull(commandId);
            Objects.requireNonNull(siteId);
            Objects.requireNonNull(agentId);
            Objects.requireNonNull(cidr);
            Objects.requireNonNull(issuedAt);
            Objects.requireNonNull(expiresAt);
        }
    }

    public record LocalNetwork(int interfaceIndex, boolean up, String address, int prefixLength) {
    }

    public record Target(int interfaceIndex, String sourceAddress, String address) {
    }

    public record Plan(Command command, List<Target> targets, String reason) {
        public Plan {
            targets = List.copyOf(targets);
        }
    }

    public record Result(Command command, boolean complete, String reason) {
    }

    /**
     * Um plano não concede autorização nem confirma que as interfaces ou CIDRs
     * continuem atuais. A integração deve revalidá-los antes de qualquer E/S.
     */
    public static Plan plan(Command command, List<String> allowedCidrs,
                            List<LocalNetwork> interfaces, Instant now) {
        Objects.requireNonNull(command);
        Objects.requireNonNull(allowedCidrs);
        Objects.requireNonNull(interfaces);
        Objects.requireNonNull(now);
        if (command.issuedAt().isAfter(now) || !now.isBefore(command.expiresAt())
                || !command.expiresAt().isAfter(command.issuedAt())
                || Duration.between(command.issuedAt(), command.expiresAt()).compareTo(Duration.ofSeconds(30)) > 0) {
            return denied(command, "Comando fora da validade");
        }
        try {
            Range requested = Range.parse(command.cidr());
            List<Range> allowed = allowedCidrs.stream().map(Range::parse).toList();
            if (allowed.isEmpty()) {
                return denied(command, "Política vazia: nenhum alvo autorizado");
            }
            Set<Key> counted = new HashSet<>();
            List<Target> targets = new ArrayList<>();
            for (LocalNetwork local : interfaces) {
                if (!local.up() || local.interfaceIndex() <= 0) {
                    continue;
                }
                long source = parseAddress(local.address());
                if (blocked(source)) {
                    continue;
                }
                Range connected = Range.of(source, local.prefixLength());
                for (Range policy : allowed) {
                    long first = Math.max(requested.first(), Math.max(policy.first(), connected.first()));
                    long last = Math.min(requested.last(), Math.min(policy.last(), connected.last()));
                    for (long ip = first; ip <= last; ip++) {
                        Key key = new Key(local.interfaceIndex(), ip);
                        if (!counted.add(key)) {
                            continue;
                        }
                        if (counted.size() > MAX_ADDRESSES) {
                            return denied(command, "Interseção excede 256 endereços");
                        }
                        if (!blocked(ip) && ip != source
                                && !(local.prefixLength() <= 30
                                && (ip == connected.first() || ip == connected.last()))) {
                            targets.add(new Target(local.interfaceIndex(), format(source), format(ip)));
                        }
                    }
                }
            }
            targets.sort(Comparator.comparingInt(Target::interfaceIndex).thenComparing(Target::address));
            return new Plan(command, targets, targets.isEmpty() ? "Nenhum alvo local autorizado" : null);
        } catch (IllegalArgumentException | NullPointerException exception) {
            return denied(command, "CIDR ou interface IPv4 inválido");
        }
    }

    /**
     * A chamada nativa ResolveIpNetEntry2 não oferece prazo/cancelamento
     * documentado; não a iniciar enquanto o limite rígido não puder ser imposto.
     */
    public static Result collect(Plan plan) {
        Objects.requireNonNull(plan);
        return new Result(plan.command(), false, plan.reason() != null ? plan.reason()
                : "Coleta desabilitada: prazo nativo de 250 ms não garantido");
    }

    private static Plan denied(Command command, String reason) {
        return new Plan(command, List.of(), reason);
    }

    private record Key(int index, long address) {
    }

    private record Range(long first, long last) {
        static Range parse(String text) {
            Objects.requireNonNull(text);
            String[] parts = text.split("/", -1);
            if (parts.length != 2 || !parts[1].matches("0|[1-9][0-9]?")) {
                throw new IllegalArgumentException();
            }
            return of(parseAddress(parts[0]), Integer.parseInt(parts[1]));
        }

        static Range of(long address, int prefix) {
            if (prefix < 0 || prefix > 32) {
                throw new IllegalArgumentException();
            }
            long mask = prefix == 0 ? 0 : (0xffffffffL << (32 - prefix)) & 0xffffffffL;
            long first = address & mask;
            return new Range(first, first | (~mask & 0xffffffffL));
        }
    }

    private static long parseAddress(String value) {
        Objects.requireNonNull(value);
        String[] parts = value.split("\\.", -1);
        if (parts.length != 4) {
            throw new IllegalArgumentException();
        }
        long result = 0;
        for (String part : parts) {
            if (!part.matches("0|[1-9][0-9]{0,2}")) {
                throw new IllegalArgumentException();
            }
            int octet = Integer.parseInt(part);
            if (octet > 255) {
                throw new IllegalArgumentException();
            }
            result = (result << 8) | octet;
        }
        return result;
    }

    private static boolean blocked(long ip) {
        return (ip >>> 24) == 0 || (ip >>> 24) == 127 || (ip >>> 28) >= 14
                || (ip >>> 16) == 0xa9fe
                || ip == 0x646464c8L || ip == 0xc00000c0L;
    }

    private static String format(long ip) {
        return (ip >>> 24) + "." + ((ip >>> 16) & 255) + "."
                + ((ip >>> 8) & 255) + "." + (ip & 255);
    }
}
