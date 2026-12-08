package com.hsf.hotel.integration.captcha;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stand-in for Cloudflare's siteverify endpoint. Answers by token:
 * {@code pass:<action>} passes with that action, {@code pass} passes with no action (like
 * Cloudflare's test keys), anything else fails with {@code invalid-input-response}.
 */
final class FakeSiteverify implements AutoCloseable {

    final List<Map<String, String>> requests = new CopyOnWriteArrayList<>();
    private final HttpServer server;

    FakeSiteverify() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/siteverify", exchange -> {
            Map<String, String> form = new HashMap<>();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            for (String pair : body.split("&")) {
                String[] kv = pair.split("=", 2);
                form.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                        kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
            }
            requests.add(form);
            String token = form.getOrDefault("response", "");
            String json;
            if (token.startsWith("pass:")) {
                json = "{\"success\":true,\"error-codes\":[],\"hostname\":\"nhuvillas.vn\",\"action\":\""
                        + token.substring(5) + "\"}";
            } else if (token.equals("pass")) {
                json = "{\"success\":true,\"error-codes\":[],\"hostname\":\"example.com\",\"metadata\":{\"result_with_testing_key\":true}}";
            } else {
                json = "{\"success\":false,\"error-codes\":[\"invalid-input-response\"]}";
            }
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/siteverify";
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
