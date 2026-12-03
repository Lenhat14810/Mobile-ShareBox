package com.example.shareboxapp.data;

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
import retrofit2.Retrofit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

public final class SupabaseSignupTransportTest {
    private static final String REDIRECT = "https://lenhat14810.github.io/sharebox-confirm/";
    private static final InetAddress LOOPBACK = address(1);
    private static final InetAddress UNBOUND_LOOPBACK = address(2);

    @Test public void pkceChallengeMatchesTheS256ReferenceVector() throws Exception {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
                SupabaseSessionRepository.pkceChallenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"));
    }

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

            try (Response response = SupabaseSessionRepository.emailRequestClient(oldClient)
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
            try (Response response = SupabaseSessionRepository.emailRequestClient(base)
                    .newCall(signupRequest(server.port())).execute()) {
                assertEquals(503, response.code());
            }
            assertEquals(1, server.delivered.get());
        }
    }

    @Test public void droppedResponseLeavesSignupUncertainAndIsNotReplayed() throws Exception {
        try (SignupServer server = new SignupServer(0)) {
            SupabaseSessionRepository.Api api = signupApi(server.port(), LOOPBACK);
            SupabaseSessionRepository.EmailRequestBody body = emailRequestBody();
            assertThrows(SupabaseSessionRepository.EmailRequestUncertain.class,
                    () -> SupabaseSessionRepository.executeEmailRequest(api.signUp(REDIRECT, body), body));
            assertEquals(1, server.delivered.get());
        }
    }

    @Test public void failureBeforeSendingLetsTheUserRetrySignup() throws Exception {
        try (SignupServer server = new SignupServer(200)) {
            SupabaseSessionRepository.Api api = signupApi(server.port(), UNBOUND_LOOPBACK);
            SupabaseSessionRepository.EmailRequestBody body = emailRequestBody();
            IOException failure = assertThrows(IOException.class,
                    () -> SupabaseSessionRepository.executeEmailRequest(api.signUp(REDIRECT, body), body));
            assertFalse(failure instanceof SupabaseSessionRepository.EmailRequestUncertain);
            assertEquals(0, server.delivered.get());
        }
    }

    @Test public void rateLimitPreservesTheServerRetryDelay() throws Exception {
        try (SignupServer server = new SignupServer(429)) {
            SupabaseSessionRepository.Api api = signupApi(server.port(), LOOPBACK);
            SupabaseSessionRepository.EmailRequestBody body = emailRequestBody();
            SupabaseSessionRepository.Failure failure = assertThrows(SupabaseSessionRepository.Failure.class,
                    () -> SupabaseSessionRepository.executeEmailRequest(api.signUp(REDIRECT, body), body));
            assertTrue(failure.rateLimited());
            assertEquals(90, failure.retryAfterSeconds);
            assertEquals(1, server.delivered.get());
        }
    }

    private static SupabaseSessionRepository.Api signupApi(int port, InetAddress address) {
        OkHttpClient base = new OkHttpClient.Builder()
                .dns(host -> List.of(address))
                .proxy(Proxy.NO_PROXY)
                .build();
        return new Retrofit.Builder()
                .baseUrl("http://signup.test:" + port + "/")
                .client(SupabaseSessionRepository.emailRequestClient(base))
                .build().create(SupabaseSessionRepository.Api.class);
    }

    private static SupabaseSessionRepository.EmailRequestBody emailRequestBody() {
        return new SupabaseSessionRepository.EmailRequestBody(
                RequestBody.create(MediaType.get("application/json"), "{}"));
    }

    private static Request signupRequest(int port) {
        return new Request.Builder()
                .url("http://signup.test:" + port + "/auth/v1/signup")
                .post(emailRequestBody())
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
            if (status == 0) return;
            String headers;
            switch (status) {
                case 429: headers = "429 Too Many Requests\r\nRetry-After: 90\r\n"; break;
                case 503: headers = "503 Service Unavailable\r\nRetry-After: 0\r\n"; break;
                default: headers = "200 OK\r\n"; break;
            }
            socket.getOutputStream().write(("HTTP/1.1 " + headers
                    + "Content-Length: 0\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        }

        @Override public void close() throws IOException {
            listener.close();
            worker.shutdownNow();
        }
    }
}
