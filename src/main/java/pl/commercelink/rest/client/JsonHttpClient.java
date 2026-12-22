package pl.commercelink.rest.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

class JsonHttpClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(60);

    private final Duration defaultRequestTimeout;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    JsonHttpClient() {
        this(DEFAULT_REQUEST_TIMEOUT);
    }

    JsonHttpClient(Duration defaultRequestTimeout) {
        this.defaultRequestTimeout = defaultRequestTimeout;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
    }

    HttpResponse<String> send(HttpRequest request) {
        return send(request, HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Waits for the whole response within the request's timeout. The JDK's own timeout ends at the response headers, so
     * a server that stops sending the body would block the caller for good.
     */
    private <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> bodyHandler) {
        Duration timeout = request.timeout().orElse(defaultRequestTimeout);
        CompletableFuture<HttpResponse<T>> response = httpClient.sendAsync(request, bodyHandler);
        try {
            return response.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            throw requestFailed(e.getCause());
        } catch (TimeoutException e) {
            response.cancel(true);
            throw requestFailed(new HttpTimeoutException("response not received within " + timeout));
        } catch (InterruptedException e) {
            response.cancel(true);
            throw requestFailed(e);
        }
    }

    private static RuntimeException requestFailed(Throwable cause) {
        return new RuntimeException("HTTP request failed", cause);
    }

    HttpResponse<String> sendAndCheckStatus(HttpRequest request) {
        HttpResponse<String> response = send(request);
        int statusCode = response.statusCode();
        if (statusCode >= 400) {
            throw new HttpClientException(statusCode, response.body());
        }
        return response;
    }

    BinaryResponse sendForBytes(HttpRequest request) {
        HttpResponse<byte[]> response = send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() >= 400) {
            throw new HttpClientException(response.statusCode(),
                    new String(response.body(), java.nio.charset.StandardCharsets.UTF_8));
        }
        String contentType = response.headers().firstValue("Content-Type").orElse(null);
        return new BinaryResponse(response.body(), contentType);
    }

    <T> T sendAndParse(HttpRequest request, Class<T> responseType) {
        HttpResponse<String> response = sendAndCheckStatus(request);
        if (responseType == Void.class || responseType == void.class) {
            return null;
        }
        return parseJson(response.body(), responseType);
    }

    <T> T sendAndParse(HttpRequest request, TypeReference<T> responseType) {
        HttpResponse<String> response = sendAndCheckStatus(request);
        return parseJson(response.body(), responseType);
    }

    String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize to JSON", e);
        }
    }

    <T> T parseJson(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse JSON response", e);
        }
    }

    <T> T parseJson(String json, TypeReference<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse JSON response", e);
        }
    }

    HttpRequest.BodyPublisher jsonBodyPublisher(Object body) {
        return HttpRequest.BodyPublishers.ofString(toJson(body));
    }

}
