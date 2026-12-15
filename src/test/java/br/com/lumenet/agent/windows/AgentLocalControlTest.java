package br.com.lumenet.agent.windows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AgentLocalControlTest {
    private static final String CODE = "A".repeat(43);
    private static final String FIRST = "1".repeat(32);
    private static final String SECOND = "2".repeat(32);

    @Test
    void forwardsPairAndRenewAndDoesNotLogSecrets() throws Exception {
        AgentChannelClient client = mock(AgentChannelClient.class);
        doThrow(new IOException("dados protegidos " + CODE)).when(client).renew(CODE);
        var output = new ByteArrayOutputStream();
        var error = new ByteArrayOutputStream();
        AgentLocalControl.run(new ByteArrayInputStream(frames(FIRST, 1, SECOND, 2)),
                new PrintStream(output), new PrintStream(error),
                new WindowsAgentApplication.Communication(client, false));
        verify(client).pair(CODE);
        verify(client).renew(CODE);
        String result = output.toString(StandardCharsets.UTF_8);
        assertTrue(result.contains("LUMENET-CONTROL:" + FIRST + ":OK"));
        assertTrue(result.contains("LUMENET-CONTROL:" + SECOND + ":FAIL"));
        assertFalse(result.contains(CODE));
        assertFalse(error.toString(StandardCharsets.UTF_8).contains(CODE));
    }

    @Test
    void rejectsUnconfiguredAndIncompleteFrames() {
        var output = new ByteArrayOutputStream();
        var error = new ByteArrayOutputStream();
        byte[] frame = frames(FIRST, 1, SECOND, 2);
        AgentLocalControl.run(new ByteArrayInputStream(frame, 0, 76),
                new PrintStream(output), new PrintStream(error), null);
        assertTrue(output.toString(StandardCharsets.UTF_8).contains(FIRST + ":FAIL"));
        output.reset();
        AgentLocalControl.run(new ByteArrayInputStream(frame, 0, 10),
                new PrintStream(output), new PrintStream(error), null);
        assertEquals("", output.toString(StandardCharsets.UTF_8));
        assertTrue(error.toString(StandardCharsets.UTF_8).contains("incompleta"));
    }

    private static byte[] frames(String first, int operation, String second, int next) {
        var result = new ByteArrayOutputStream();
        result.writeBytes(first.getBytes(StandardCharsets.US_ASCII));
        result.write(operation);
        result.writeBytes(CODE.getBytes(StandardCharsets.US_ASCII));
        result.writeBytes(second.getBytes(StandardCharsets.US_ASCII));
        result.write(next);
        result.writeBytes(CODE.getBytes(StandardCharsets.US_ASCII));
        return result.toByteArray();
    }
}
