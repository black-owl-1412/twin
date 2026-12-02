package dev.twin.explain;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * A fake OpenAI-compatible server on a random local port (the JDK's built-in HTTP server). Answers are queued in
 * advance; each request takes the next one. The request bodies are kept so tests can inspect the prompts.
 */
public final class StubLlm implements AutoCloseable {

    record Answer(int status, String body, Duration delay) {}

    private final HttpServer server;
    private final Deque<Answer> answers = new ArrayDeque<>();
    public final List<String> requests = new ArrayList<>();

    public StubLlm() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/v1/chat/completions", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Answer answer = answers.isEmpty() ? new Answer(500, "no answer queued", Duration.ZERO) : answers.poll();
            try {
                Thread.sleep(answer.delay());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = answer.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(answer.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    /** A normal reply whose message content is {@code content}. */
    public StubLlm reply(String content) {
        return reply(content, "stop");
    }

    public StubLlm reply(String content, String finishReason) {
        String escaped = content.replace("\\", "\\\\").replace("\"", "\\\"");
        answers.add(new Answer(
                200,
                "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"" + escaped
                        + "\"},\"finish_reason\":\"" + finishReason + "\"}]}",
                Duration.ZERO));
        return this;
    }

    public StubLlm error(int status, String body) {
        answers.add(new Answer(status, body, Duration.ZERO));
        return this;
    }

    public StubLlm slowReply(Duration delay) {
        answers.add(new Answer(200, "{}", delay));
        return this;
    }

    public LlmClient client(Duration timeout) {
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        return new LlmClient(new LlmClient.Config(base, "test-model", "test-key", timeout, 300));
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
