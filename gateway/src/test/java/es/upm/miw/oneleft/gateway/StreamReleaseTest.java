package es.upm.miw.oneleft.gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * #162: every open app keeps a real-time stream (Server-Sent Events) through the gateway, which relays it with one
 * Tomcat thread. When the app goes away, that thread and its connection to the service must be released, or after
 * enough apps have opened and closed their streams the gateway stops answering every request.
 * <p>
 * The plans service is replaced by a stub whose stream never ends and sends a heartbeat, like the real one. The
 * gateway runs with a tiny thread pool, and more streams than threads are opened and closed one after another.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "oneleft.rate-limit.enabled=false",
        "server.tomcat.threads.max=" + StreamReleaseTest.THREADS,
        "server.tomcat.threads.min-spare=1"})
@Import(StreamReleaseTest.Tokens.class)
class StreamReleaseTest {

    static final int THREADS = 4;
    private static final int STREAMS = 3 * THREADS;
    private static final String STREAM = "/api/v1/plans/events/stream";
    private static final Duration HEARTBEAT = Duration.ofMillis(50);
    private static final Duration ANSWER_WITHIN = Duration.ofSeconds(5);
    private static final AtomicInteger OPEN_IN_PLANS = new AtomicInteger();
    private static final HttpServer PLANS = startPlans();

    private static HttpServer startPlans() {
        try {
            var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.setExecutor(Executors.newCachedThreadPool());
            server.createContext("/", StreamReleaseTest::answer);
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void answer(HttpExchange exchange) throws IOException {
        exchange.getRequestBody().readAllBytes();
        if (!STREAM.equals(exchange.getRequestURI().getPath())) {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, 2);
            exchange.getResponseBody().write("[]".getBytes(StandardCharsets.UTF_8));
            exchange.close();
            return;
        }
        OPEN_IN_PLANS.incrementAndGet();
        try (exchange) {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            var body = exchange.getResponseBody();
            body.write("event:ready\ndata:ok\n\n".getBytes(StandardCharsets.UTF_8));
            body.flush();
            // Endless stream with a heartbeat: it only ends when whoever reads it goes away
            while (true) {
                Thread.sleep(HEARTBEAT.toMillis());
                body.write(":ping\n\n".getBytes(StandardCharsets.UTF_8));
                body.flush();
            }
        } catch (IOException | InterruptedException gone) {
            // The gateway closed its connection
        } finally {
            OPEN_IN_PLANS.decrementAndGet();
        }
    }

    @DynamicPropertySource
    static void plans(DynamicPropertyRegistry registry) {
        registry.add("PLANS_URL", () -> "http://localhost:" + PLANS.getAddress().getPort());
    }

    @AfterAll
    static void stopPlans() {
        PLANS.stop(0);
    }

    @LocalServerPort
    private int port;

    @Test
    void streamsWhoseAppHasGoneReleaseTheirThreadAndTheirConnection() throws Exception {
        for (int i = 0; i < STREAMS; i++) {
            assertThat(openAndLeave()).as("stream %d of %d is answered", i + 1, STREAMS).contains("event:ready");
        }

        assertThat(get("/api/v1/plans/mine").statusCode()).isEqualTo(200);
        await().atMost(ANSWER_WITHIN).untilAsserted(() -> assertThat(OPEN_IN_PLANS).hasValue(0));
    }

    /** Opens the stream like the app does, waits for its first event and goes away without saying anything. */
    private String openAndLeave() throws IOException {
        try (var app = new Socket("localhost", this.port)) {
            app.setSoTimeout((int) ANSWER_WITHIN.toMillis());
            var request = "GET " + STREAM + " HTTP/1.1\r\nHost: localhost\r\nAccept: text/event-stream\r\n"
                    + "Authorization: Bearer " + Tokens.VALID + "\r\n\r\n";
            app.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            app.getOutputStream().flush();
            var reader = new BufferedReader(new InputStreamReader(app.getInputStream(), StandardCharsets.UTF_8));
            var received = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null && !line.startsWith("event:ready")) {
                received.append(line).append('\n');
            }
            return received.append(line).toString();
        } catch (java.net.SocketTimeoutException timeout) {
            return "no answer within " + ANSWER_WITHIN;
        }
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path))
                    .header("Authorization", "Bearer " + Tokens.VALID).timeout(ANSWER_WITHIN).build();
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    /** One valid token instead of Keycloak. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Tokens {

        static final String VALID = "valid.token.value";

        @Bean
        JwtDecoder jwtDecoder() {
            return token -> Jwt.withTokenValue(token).header("alg", "none").subject(UUID.randomUUID().toString())
                    .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build();
        }
    }
}
