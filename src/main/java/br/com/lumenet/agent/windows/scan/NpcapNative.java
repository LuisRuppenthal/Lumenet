package br.com.lumenet.agent.windows.scan;

import java.io.IOException;
import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Acesso isolado ao Npcap. Não autentica comandos nem autoriza alvos.
 * A captura só pode ser usada após validação e coordenação externas.
 */
final class NpcapNative {
    private static final int ERROR_BUFFER_SIZE = 256;
    private static final int MAX_ENTRIES = 1024;
    private static final int SNAP_LENGTH = 128;
    private static final ValueLayout.OfInt INT = ValueLayout.JAVA_INT;
    private static final AddressLayout ADDRESS = ValueLayout.ADDRESS;

    private final MethodHandle findAll;
    private final MethodHandle freeAll;
    private final MethodHandle create;
    private final MethodHandle listTimestampTypes;
    private final MethodHandle freeTimestampTypes;
    private final MethodHandle timestampTypeName;
    private final MethodHandle timestampTypeValue;
    private final MethodHandle setTimestampType;
    private final MethodHandle setSnapshotLength;
    private final MethodHandle setPromiscuous;
    private final MethodHandle setImmediateMode;
    private final MethodHandle setTimeout;
    private final MethodHandle activate;
    private final MethodHandle setNonblock;
    private final MethodHandle compile;
    private final MethodHandle setFilter;
    private final MethodHandle freeCode;
    private final MethodHandle datalink;
    private final MethodHandle sendPacket;
    private final MethodHandle nextPacket;
    private final MethodHandle getError;
    private final MethodHandle close;

    private NpcapNative(SymbolLookup library) throws IOException {
        Linker linker = Linker.nativeLinker();
        findAll = bind(linker, library, "pcap_findalldevs", FunctionDescriptor.of(INT, ADDRESS, ADDRESS));
        freeAll = bind(linker, library, "pcap_freealldevs", FunctionDescriptor.ofVoid(ADDRESS));
        create = bind(linker, library, "pcap_create", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
        listTimestampTypes = bind(linker, library, "pcap_list_tstamp_types",
                FunctionDescriptor.of(INT, ADDRESS, ADDRESS));
        freeTimestampTypes = bind(linker, library, "pcap_free_tstamp_types", FunctionDescriptor.ofVoid(ADDRESS));
        timestampTypeName = bind(linker, library, "pcap_tstamp_type_val_to_name", FunctionDescriptor.of(ADDRESS, INT));
        timestampTypeValue = bind(linker, library, "pcap_tstamp_type_name_to_val", FunctionDescriptor.of(INT, ADDRESS));
        setTimestampType = bind(linker, library, "pcap_set_tstamp_type", FunctionDescriptor.of(INT, ADDRESS, INT));
        setSnapshotLength = bind(linker, library, "pcap_set_snaplen", FunctionDescriptor.of(INT, ADDRESS, INT));
        setPromiscuous = bind(linker, library, "pcap_set_promisc", FunctionDescriptor.of(INT, ADDRESS, INT));
        setImmediateMode = bind(linker, library, "pcap_set_immediate_mode", FunctionDescriptor.of(INT, ADDRESS, INT));
        setTimeout = bind(linker, library, "pcap_set_timeout", FunctionDescriptor.of(INT, ADDRESS, INT));
        activate = bind(linker, library, "pcap_activate", FunctionDescriptor.of(INT, ADDRESS));
        setNonblock = bind(linker, library, "pcap_setnonblock", FunctionDescriptor.of(INT, ADDRESS, INT, ADDRESS));
        compile = bind(linker, library, "pcap_compile",
                FunctionDescriptor.of(INT, ADDRESS, ADDRESS, ADDRESS, INT, INT));
        setFilter = bind(linker, library, "pcap_setfilter", FunctionDescriptor.of(INT, ADDRESS, ADDRESS));
        freeCode = bind(linker, library, "pcap_freecode", FunctionDescriptor.ofVoid(ADDRESS));
        datalink = bind(linker, library, "pcap_datalink", FunctionDescriptor.of(INT, ADDRESS));
        sendPacket = bind(linker, library, "pcap_sendpacket", FunctionDescriptor.of(INT, ADDRESS, ADDRESS, INT));
        nextPacket = bind(linker, library, "pcap_next_ex", FunctionDescriptor.of(INT, ADDRESS, ADDRESS, ADDRESS));
        getError = bind(linker, library, "pcap_geterr", FunctionDescriptor.of(ADDRESS, ADDRESS));
        close = bind(linker, library, "pcap_close", FunctionDescriptor.ofVoid(ADDRESS));
    }

    static NpcapNative load() throws IOException {
        if (!System.getProperty("os.name").startsWith("Windows") || ADDRESS.byteSize() != 8) {
            throw new IOException("Npcap requer Windows de 64 bits");
        }
        String root = System.getenv("SystemRoot");
        if (root == null || root.isBlank()) {
            throw new IOException("Diretório do Windows não disponível");
        }
        Path library = Path.of(root, "System32", "Npcap", "wpcap.dll").toAbsolutePath().normalize();
        if (!Files.isRegularFile(library)) {
            throw new IOException("Biblioteca Npcap não encontrada no diretório do Windows");
        }
        try {
            return new NpcapNative(SymbolLookup.libraryLookup(library, Arena.global()));
        } catch (IllegalArgumentException | IllegalCallerException exception) {
            throw new IOException("Não foi possível carregar a biblioteca Npcap", exception);
        }
    }

    List<Adapter> adapters() throws IOException {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment list = arena.allocate(ADDRESS);
            MemorySegment error = arena.allocate(ERROR_BUFFER_SIZE);
            int status = (int) invoke(findAll, list, error);
            MemorySegment first = list.get(ADDRESS, 0);
            if (status != 0) {
                if (first.address() != 0) {
                    invoke(freeAll, first);
                }
                throw new IOException("Não foi possível enumerar adaptadores Npcap: " + error.getString(0));
            }
            try {
                List<Adapter> result = new ArrayList<>();
                Set<Long> visited = new HashSet<>();
                for (MemorySegment current = first; current.address() != 0;) {
                    requireNewPointer(visited, current, "adaptadores");
                    MemorySegment entry = current.reinterpret(40);
                    String name = nativeString(entry.get(ADDRESS, 8));
                    List<Inet4Address> addresses = addresses(entry.get(ADDRESS, 24));
                    result.add(new Adapter(name, addresses));
                    current = entry.get(ADDRESS, 0);
                }
                return List.copyOf(result);
            } finally {
                if (first.address() != 0) {
                    invoke(freeAll, first);
                }
            }
        }
    }

    private static List<Inet4Address> addresses(MemorySegment first) throws IOException {
        List<Inet4Address> result = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        for (MemorySegment current = first; current.address() != 0;) {
            requireNewPointer(visited, current, "endereços");
            MemorySegment entry = current.reinterpret(40);
            MemorySegment address = entry.get(ADDRESS, 8);
            if (address.address() != 0) {
                MemorySegment socket = address.reinterpret(16);
                if (socket.get(ValueLayout.JAVA_SHORT, 0) == 2) {
                    byte[] bytes = socket.asSlice(4, 4).toArray(ValueLayout.JAVA_BYTE);
                    result.add((Inet4Address) InetAddress.getByAddress(bytes));
                }
            }
            current = entry.get(ADDRESS, 0);
        }
        return List.copyOf(result);
    }

    static Adapter selectAdapter(List<Adapter> adapters, Inet4Address localAddress) throws IOException {
        Objects.requireNonNull(adapters);
        Objects.requireNonNull(localAddress);
        List<Adapter> matches = adapters.stream()
                .filter(adapter -> adapter.addresses().contains(localAddress)).toList();
        if (matches.size() != 1) {
            throw new IOException("Não foi possível identificar um único adaptador Npcap para o IPv4 local");
        }
        return matches.getFirst();
    }

    List<String> timestampTypes(Adapter adapter) throws IOException {
        Objects.requireNonNull(adapter);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(ERROR_BUFFER_SIZE);
            MemorySegment handle = (MemorySegment) invoke(create, arena.allocateFrom(adapter.name()), error);
            if (handle.address() == 0) {
                throw new IOException("Não foi possível consultar o adaptador Npcap: " + error.getString(0));
            }
            try {
                MemorySegment pointer = arena.allocate(ADDRESS);
                int count = (int) invoke(listTimestampTypes, handle, pointer);
                if (count < 0 || count > MAX_ENTRIES) {
                    throw failure(handle, "Não foi possível consultar os tipos de timestamp");
                }
                if (count == 0) {
                    return List.of("host");
                }
                MemorySegment entries = pointer.get(ADDRESS, 0);
                if (entries.address() == 0) {
                    throw new IOException("Lista de timestamps Npcap indisponível");
                }
                try {
                    MemorySegment values = entries.reinterpret((long) count * INT.byteSize());
                    List<String> result = new ArrayList<>();
                    for (int index = 0; index < count; index++) {
                        int value = values.getAtIndex(INT, index);
                        result.add(nativeString((MemorySegment) invoke(timestampTypeName, value)));
                    }
                    return List.copyOf(result);
                } finally {
                    invoke(freeTimestampTypes, entries);
                }
            } finally {
                invoke(close, handle);
            }
        }
    }

    Session open(Adapter adapter, Inet4Address target) throws IOException {
        Objects.requireNonNull(adapter);
        Objects.requireNonNull(target);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(ERROR_BUFFER_SIZE);
            MemorySegment handle = (MemorySegment) invoke(create, arena.allocateFrom(adapter.name()), error);
            if (handle.address() == 0) {
                throw new IOException("Não foi possível abrir o adaptador Npcap: " + error.getString(0));
            }
            boolean ready = false;
            try {
                configure(handle, arena);
                int activation = (int) invoke(activate, handle);
                if (activation != 0) {
                    throw failure(handle, "Não foi possível ativar captura Npcap sem avisos (código "
                            + activation + ")");
                }
                if ((int) invoke(datalink, handle) != 1) {
                    throw new IOException("O adaptador não fornece quadros Ethernet");
                }
                if ((int) invoke(setNonblock, handle, 1, error) != 0) {
                    throw new IOException("Não foi possível habilitar leitura não bloqueante: " + error.getString(0));
                }
                MemorySegment program = arena.allocate(16, 8);
                String address = target.getHostAddress();
                String filter = "(arp and (src host " + address + " or dst host " + address
                        + ")) or (icmp and host " + address + ")";
                if ((int) invoke(compile, handle, program, arena.allocateFrom(filter), 1, 0) != 0) {
                    throw failure(handle, "Não foi possível compilar o filtro ARP");
                }
                try {
                    if ((int) invoke(setFilter, handle, program) != 0) {
                        throw failure(handle, "Não foi possível aplicar o filtro ARP");
                    }
                } finally {
                    invoke(freeCode, program);
                }
                ready = true;
                return new Session(handle, adapter, target);
            } finally {
                if (!ready) {
                    invoke(close, handle);
                }
            }
        }
    }

    void validateConfiguration(Adapter adapter) throws IOException {
        Objects.requireNonNull(adapter);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(ERROR_BUFFER_SIZE);
            MemorySegment handle = (MemorySegment) invoke(create, arena.allocateFrom(adapter.name()), error);
            if (handle.address() == 0) {
                throw new IOException("Não foi possível consultar o adaptador Npcap: " + error.getString(0));
            }
            try {
                configure(handle, arena);
            } finally {
                invoke(close, handle);
            }
        }
    }

    private void configure(MemorySegment handle, Arena arena) throws IOException {
        int timestampType = (int) invoke(timestampTypeValue, arena.allocateFrom("host_lowprec"));
        if (timestampType < 0 || (int) invoke(setTimestampType, handle, timestampType) != 0) {
            throw new IOException("Timestamp sincronizado com o relógio do host indisponível");
        }
        check(handle, setSnapshotLength, SNAP_LENGTH);
        check(handle, setPromiscuous, 0);
        check(handle, setImmediateMode, 1);
        check(handle, setTimeout, 1);
    }

    private void check(MemorySegment handle, MethodHandle operation, int value) throws IOException {
        if ((int) invoke(operation, handle, value) != 0) {
            throw failure(handle, "Não foi possível configurar o adaptador Npcap");
        }
    }

    private IOException failure(MemorySegment handle, String message) throws IOException {
        MemorySegment error = (MemorySegment) invoke(getError, handle);
        return new IOException(message + ": " + nativeString(error));
    }

    private static MethodHandle bind(Linker linker, SymbolLookup library, String name,
                                     FunctionDescriptor descriptor) throws IOException {
        MemorySegment symbol = library.find(name)
                .orElseThrow(() -> new IOException("Função Npcap indisponível: " + name));
        return linker.downcallHandle(symbol, descriptor);
    }

    private static Object invoke(MethodHandle method, Object... arguments) throws IOException {
        try {
            return method.invokeWithArguments(arguments);
        } catch (RuntimeException | Error exception) {
            throw exception;
        } catch (Throwable exception) {
            throw new IOException("Falha na chamada nativa Npcap", exception);
        }
    }

    private static void requireNewPointer(Set<Long> visited, MemorySegment pointer, String kind) throws IOException {
        if (visited.size() >= MAX_ENTRIES || !visited.add(pointer.address())) {
            throw new IOException("Lista Npcap inválida de " + kind);
        }
    }

    private static String nativeString(MemorySegment pointer) throws IOException {
        if (pointer.address() == 0) {
            throw new IOException("Texto Npcap indisponível");
        }
        MemorySegment text = pointer.reinterpret(1024);
        for (int index = 0; index < 1024; index++) {
            if (text.get(ValueLayout.JAVA_BYTE, index) == 0) {
                return text.asSlice(0, index + 1).getString(0);
            }
        }
        throw new IOException("Texto Npcap excede o limite");
    }

    record Adapter(String name, List<Inet4Address> addresses) {
        Adapter {
            Objects.requireNonNull(name);
            addresses = List.copyOf(addresses);
        }
    }

    record CapturedFrame(byte[] bytes, long seconds, int microseconds) {
        CapturedFrame {
            bytes = bytes.clone();
            if (microseconds < 0 || microseconds >= 1_000_000) {
                throw new IllegalArgumentException("Timestamp Npcap inválido");
            }
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }
    }

    final class Session implements NpcapProbe.Capture {
        private final MemorySegment handle;
        private final Adapter adapter;
        private final Inet4Address target;
        private final Thread owner = Thread.currentThread();
        private boolean closed;

        private Session(MemorySegment handle, Adapter adapter, Inet4Address target) {
            this.handle = handle;
            this.adapter = adapter;
            this.target = target;
        }

        @Override
        public void sendRequest(byte[] localMac, Inet4Address localAddress) throws IOException {
            requireOpen();
            if (!adapter.addresses().contains(localAddress)) {
                throw new IOException("IPv4 local não pertence ao adaptador Npcap");
            }
            byte[] frame = ArpFrames.request(localMac, localAddress, target);
            sendFrame(frame);
        }

        @Override
        public void sendEchoRequest(byte[] localMac, byte[] targetMac, Inet4Address localAddress,
                                    byte[] challenge) throws IOException {
            requireOpen();
            if (!adapter.addresses().contains(localAddress)) {
                throw new IOException("IPv4 local não pertence ao adaptador Npcap");
            }
            byte[] frame = IcmpEchoFrames.request(localMac, targetMac, localAddress, target, challenge);
            sendFrame(frame);
        }

        private void sendFrame(byte[] frame) throws IOException {
            try (Arena arena = Arena.ofConfined()) {
                MemorySegment data = arena.allocateFrom(ValueLayout.JAVA_BYTE, frame);
                if ((int) invoke(sendPacket, handle, data, frame.length) != 0) {
                    throw failure(handle, "Falha ao enviar o quadro Ethernet");
                }
            }
        }

        @Override
        public Optional<CapturedFrame> next() throws IOException {
            requireOpen();
            try (Arena arena = Arena.ofConfined()) {
                MemorySegment headerPointer = arena.allocate(ADDRESS);
                MemorySegment dataPointer = arena.allocate(ADDRESS);
                int status = (int) invoke(nextPacket, handle, headerPointer, dataPointer);
                if (status == 0) {
                    return Optional.empty();
                }
                if (status != 1) {
                    throw failure(handle, "Falha ao ler o quadro Ethernet");
                }
                MemorySegment header = headerPointer.get(ADDRESS, 0);
                MemorySegment data = dataPointer.get(ADDRESS, 0);
                if (header.address() == 0 || data.address() == 0) {
                    throw new IOException("Quadro Npcap sem cabeçalho ou dados");
                }
                MemorySegment metadata = header.reinterpret(16);
                long seconds = Integer.toUnsignedLong(metadata.get(INT, 0));
                int microseconds = metadata.get(INT, 4);
                long length = Integer.toUnsignedLong(metadata.get(INT, 8));
                if (length > SNAP_LENGTH) {
                    throw new IOException("Quadro Npcap excede o limite de captura");
                }
                if (microseconds < 0 || microseconds >= 1_000_000) {
                    throw new IOException("Timestamp Npcap inválido");
                }
                return Optional.of(new CapturedFrame(data.reinterpret(length).toArray(ValueLayout.JAVA_BYTE),
                        seconds, microseconds));
            }
        }

        private void requireOpen() {
            if (Thread.currentThread() != owner) {
                throw new IllegalStateException("Captura Npcap pertence a outra thread");
            }
            if (closed) {
                throw new IllegalStateException("Captura Npcap já encerrada");
            }
        }

        @Override
        public void close() throws IOException {
            if (Thread.currentThread() != owner) {
                throw new IllegalStateException("Captura Npcap pertence a outra thread");
            }
            if (!closed) {
                invoke(NpcapNative.this.close, handle);
                closed = true;
            }
        }
    }
}
