package pl.commercelink.rest.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 10, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RestApiTimeoutTest {

    @Test
    void requestTimesOutWhenServerNeverResponds() throws Exception {
        // A bound ServerSocket accepts the TCP connection into its backlog
        // but never reads or responds, so only the request timeout can fire.
        try (ServerSocket server = new ServerSocket(0)) {
            RestApi api = RestApi.builder("http://localhost:" + server.getLocalPort())
                    .requestTimeout(Duration.ofMillis(250))
                    .build();

            RuntimeException exception = assertThrows(RuntimeException.class,
                    () -> api.fetch("/never", String.class));

            assertInstanceOf(HttpTimeoutException.class, exception.getCause());
        }
    }

    @Test
    void requestTimesOutWhenTheBodyStopsArriving() throws Exception {
        try (StalledServer server = new StalledServer()) {
            RestApi api = api(server);

            RuntimeException exception = assertThrows(RuntimeException.class, () -> api.fetch("/x", Map.class));

            assertInstanceOf(HttpTimeoutException.class, exception.getCause());
            assertTrue(server.clientClosedTheConnection());
        }
    }

    @Test
    void requestForBytesTimesOutWhenTheBodyStopsArriving() throws Exception {
        try (StalledServer server = new StalledServer()) {
            RestApi api = api(server);

            RuntimeException exception = assertThrows(RuntimeException.class,
                    () -> api.fetchBytes("/x", Map.of(), "application/pdf"));

            assertInstanceOf(HttpTimeoutException.class, exception.getCause());
        }
    }

    // the token endpoints build their requests without a timeout of their own
    @Test
    void requestWithoutItsOwnTimeoutGetsTheDefaultOne() throws Exception {
        try (StalledServer server = new StalledServer()) {
            JsonHttpClient client = new JsonHttpClient(Duration.ofMillis(250));
            HttpRequest request = HttpRequest.newBuilder(URI.create(server.url())).build();

            RuntimeException exception = assertThrows(RuntimeException.class, () -> client.send(request));

            assertInstanceOf(HttpTimeoutException.class, exception.getCause());
        }
    }

    @Test
    void interruptedCallerStopsWaitingForTheBody() throws Exception {
        try (StalledServer server = new StalledServer()) {
            RestApi api = RestApi.builder(server.url()).build();
            AtomicReference<RuntimeException> failure = new AtomicReference<>();
            Thread caller = Thread.ofPlatform().start(() ->
                    failure.set(assertThrows(RuntimeException.class, () -> api.fetch("/x", Map.class))));

            caller.interrupt();
            caller.join();

            assertInstanceOf(InterruptedException.class, failure.get().getCause());
        }
    }

    private static RestApi api(StalledServer server) {
        return RestApi.builder(server.url()).requestTimeout(Duration.ofMillis(250)).build();
    }
}
