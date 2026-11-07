package org.academy.internal.common.music.provider;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpUtilTest {
    @Test
    void postPreservesChineseSearchTerms() throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", exchange -> {
            var request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            var response = ("{\"encoded\":\"" + request + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) {
                output.write(response);
            }
        });
        server.start();
        try {
            var body = HttpUtil.formBody(Map.of("s", "某科学的超电磁炮"));
            var response = HttpUtil.postJson(url(server), body, Map.of());
            assertEquals(body, response.json().get("encoded").getAsString());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void httpAndInvalidJsonFailuresHaveUsefulMessagesWithoutQueryValues() throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", exchange -> {
            exchange.sendResponseHeaders(429, -1);
            exchange.close();
        });
        server.createContext("/invalid", exchange -> {
            var response = "<html>unavailable</html>".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) {
                output.write(response);
            }
        });
        server.start();
        try {
            var failure = assertThrows(IOException.class, () -> HttpUtil.getJson(url(server) + "?key=private", Map.of()));
            assertTrue(failure.getMessage().contains("HTTP 429"));
            assertFalse(failure.getMessage().contains("private"));
            var invalid = assertThrows(IOException.class, () -> HttpUtil.getJson(
                    url(server).replace("/search", "/invalid"), Map.of()));
            assertTrue(invalid.getMessage().contains("无效的 JSON"));
        } finally {
            server.stop(0);
        }
    }

    private static String url(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/search";
    }
}
