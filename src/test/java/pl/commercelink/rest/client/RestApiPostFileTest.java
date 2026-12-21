package pl.commercelink.rest.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RestApiPostFileTest {

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 1, 2, 3};

    record Uploaded(String location) {
    }

    private HttpServer server;
    private final AtomicReference<String> methodSeen = new AtomicReference<>();
    private final AtomicReference<String> pathSeen = new AtomicReference<>();
    private final AtomicReference<String> contentTypeSeen = new AtomicReference<>();
    private final AtomicReference<String> acceptSeen = new AtomicReference<>();
    private final AtomicReference<String> authorizationSeen = new AtomicReference<>();
    private final AtomicReference<byte[]> bodySeen = new AtomicReference<>();

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/sale/images", exchange -> {
            methodSeen.set(exchange.getRequestMethod());
            pathSeen.set(exchange.getRequestURI().getPath());
            contentTypeSeen.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            acceptSeen.set(exchange.getRequestHeaders().getFirst("Accept"));
            authorizationSeen.set(exchange.getRequestHeaders().getFirst("Authorization"));
            bodySeen.set(exchange.getRequestBody().readAllBytes());
            byte[] answer = "{\"location\":\"https://img.example/1.jpg\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(201, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private String uploadUrl() {
        return "http://localhost:" + server.getAddress().getPort() + "/sale/images";
    }

    private RestApi apiWithUnrelatedBaseUrl() {
        return RestApi.builder("http://localhost:1/api")
                .bearerToken("at-1")
                .defaultHeader("Accept", "application/vnd.allegro.public.v1+json")
                .defaultHeader("Content-Type", "application/vnd.allegro.public.v1+json")
                .build();
    }

    @Test
    void postFileSendsTheExactBytesToTheFullUrlAndParsesTheAnswer() {
        // when
        Uploaded uploaded = apiWithUnrelatedBaseUrl().postFile(uploadUrl(), JPEG, "image/jpeg", Uploaded.class);

        // then
        assertEquals("https://img.example/1.jpg", uploaded.location());
        assertEquals("POST", methodSeen.get());
        assertEquals("/sale/images", pathSeen.get());
        assertArrayEquals(JPEG, bodySeen.get());
    }

    @Test
    void postFileUsesTheGivenContentTypeInsteadOfJson() {
        // when
        apiWithUnrelatedBaseUrl().postFile(uploadUrl(), JPEG, "image/webp", Uploaded.class);

        // then
        assertEquals("image/webp", contentTypeSeen.get());
    }

    @Test
    void postFileSendsTheBearerTokenAndDefaultAccept() {
        // when
        apiWithUnrelatedBaseUrl().postFile(uploadUrl(), JPEG, "image/png", Uploaded.class);

        // then
        assertEquals("Bearer at-1", authorizationSeen.get());
        assertEquals("application/vnd.allegro.public.v1+json", acceptSeen.get());
    }
}
