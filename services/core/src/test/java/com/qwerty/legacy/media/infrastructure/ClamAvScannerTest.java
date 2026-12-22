package com.qwerty.legacy.media.infrastructure;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.qwerty.legacy.common.ApiException;
import java.io.DataInputStream;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class ClamAvScannerTest {
    /** A stand-in for clamd that reads one INSTREAM request and gives the reply. */
    private static void scanWith(String reply) throws Exception {
        try (var server = new ServerSocket(0)) {
            var thread = new Thread(() -> {
                try (var s = server.accept()) {
                    var in = new DataInputStream(s.getInputStream());
                    in.readNBytes(10);
                    for (int n = in.readInt(); n > 0; n = in.readInt()) {
                        in.readNBytes(n);
                    }
                    s.getOutputStream().write(reply.getBytes(StandardCharsets.US_ASCII));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            thread.start();
            new ClamAvScanner("localhost", server.getLocalPort()).check(new byte[100_000]);
        }
    }

    @Test
    void acceptsCleanAndRejectsEverythingElse() {
        assertThatCode(() -> scanWith("stream: OK\0")).doesNotThrowAnyException();
        assertThatThrownBy(() -> scanWith("stream: Eicar FOUND\0")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> scanWith("size limit exceeded ERROR\0")).isInstanceOf(ApiException.class);
    }
}
