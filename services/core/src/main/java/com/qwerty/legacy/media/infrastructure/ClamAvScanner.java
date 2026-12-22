package com.qwerty.legacy.media.infrastructure;

import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.media.domain.FileScanner;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Streams an upload to ClamAV. Off when no host is set; otherwise it fails closed. */
@Component
class ClamAvScanner implements FileScanner {
    private final String host;
    private final int port;

    ClamAvScanner(@Value("${app.clamav.host:}") String host, @Value("${app.clamav.port:3310}") int port) {
        this.host = host;
        this.port = port;
    }

    @Override
    public void check(byte[] data) {
        if (host.isBlank()) {
            return;
        }
        String reply;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 5_000);
            socket.setSoTimeout(120_000);
            var out = new DataOutputStream(socket.getOutputStream());
            out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            for (int at = 0; at < data.length; at += 65_536) {
                int size = Math.min(65_536, data.length - at);
                out.writeInt(size);
                out.write(data, at, size);
            }
            out.writeInt(0);
            out.flush();
            reply = new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
        } catch (IOException e) {
            throw unavailable();
        }
        if (reply.contains("FOUND")) {
            throw ApiException.badRequest("That file failed the malware scan");
        }
        if (!reply.contains("OK")) {
            throw unavailable();
        }
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Files cannot be checked right now. Try again shortly.");
    }
}
