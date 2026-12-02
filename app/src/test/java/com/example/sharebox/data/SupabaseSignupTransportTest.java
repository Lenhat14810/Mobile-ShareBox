package com.example.sharebox.data;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public final class SupabaseSignupTransportTest {
    private static final InetAddress LOOPBACK = address(1);
    private static final InetAddress UNBOUND_LOOPBACK = address(2);

    @Test public void signupTriesSecondAddressWhenFirstConnectionFails() throws Exception {
        try (SignupServer server = new SignupServer(200)) {
            OkHttpClient oldClient = new OkHttpClient.Builder()
                    .dns(host -> List.of(UNBOUND_LOOPBACK, LOOPBACK))
                    .proxy(Proxy.NO_PROXY)
                    .retryOnConnectionFailure(false)
                    .build();
            Request signup = signupRequest(server.port());
            assertThrows(IOException.class, () -> {
                try (Response ignored = oldClient.newCall(signup).execute()) {
                    // The old client never reaches the working address.
                }
            });
            assertEquals(0, server.delivered.get());

            try (Response response = SupabaseSessionRepository.signupClient(oldClient)
                    .newCall(signup).execute()) {
                assertEquals(200, response.code());
            }
            assertEquals(1, server.delivered.get());
        }
    }

    @Test public void signupIsNotReplayedAfterServerReceivesIt() throws Exception {
        try (SignupServer server = new SignupServer(503)) {
            OkHttpClient base = new OkHttpClient.Builder()
                    .dns(host -> List.of(LOOPBACK))
                    .proxy(Proxy.NO_PROXY)
                    .build();
            try (Response response = SupabaseSessionRepository.signupClient(base)
                    .newCall(signupRequest(server.port())).execute()) {
                assertEquals(503, response.code());
            }
            assertEquals(1, server.delivered.get());
        }
    }

    private static Request signupRequest(int port) {
        RequestBody body = RequestBody.create(MediaType.get("application/json"), "{}");
        return new Request.Builder()
                .url("http://signup.test:" + port + "/auth/v1/signup")
                .post(SupabaseSessionRepository.oneShotSignup(body))
                .build();
    }

    private static InetAddress address(int lastOctet) {
        try {
            return InetAddress.getByAddress(new byte[]{127, 0, 0, (byte) lastOctet});
        } catch (IOException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static final class SignupServer implements AutoCloseable {
        final AtomicInteger delivered = new AtomicInteger();
        private final ServerSocket listener;
        private final ExecutorService worker = Executors.newSingleThreadExecutor();

        SignupServer(int status) throws IOException {
            listener = new ServerSocket(0, 4, LOOPBACK);
            worker.execute(() -> {
                while (!listener.isClosed()) {
                    try (Socket socket = listener.accept()) {
                        reply(socket, status);
                    } catch (IOException failure) {
                        if (!listener.isClosed()) throw new AssertionError(failure);
                    }
                }
            });
        }

        int port() {
            return listener.getLocalPort();
        }

        private void reply(Socket socket, int status) throws IOException {
            socket.setSoTimeout(3000);
            BufferedReader input = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.US_ASCII));
            int length = 0;
            for (String line; (line = input.readLine()) != null && !line.isEmpty();) {
                if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                    length = Integer.parseInt(line.substring("content-length:".length()).trim());
                }
            }
            for (int index = 0; index < length; index++) {
                if (input.read() < 0) throw new IOException("Incomplete request");
            }
            delivered.incrementAndGet();
            String headers = status == 503 ? "503 Service Unavailable\r\nRetry-After: 0\r\n" : "200 OK\r\n";
            socket.getOutputStream().write(("HTTP/1.1 " + headers
                    + "Content-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        }

        @Override public void close() throws IOException {
            listener.close();
            worker.shutdownNow();
        }
    }
}
