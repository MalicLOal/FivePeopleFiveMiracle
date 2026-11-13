package secureview.llm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/**
 * API 명세의 LLM 서버 내부 API: POST /internal/judge, GET /internal/health.
 * 환경 변수: SR_INTERNAL_KEY(필수), SR_LLM_HOST(기본 127.0.0.1, 배포 때 VPN 주소), SR_LLM_PORT(기본 8081), OLLAMA_URL.
 */
public final class LlmServer {

    /** 업로드 상한 1MB 파일을 JSON에 담은 크기까지 받는다. */
    static final int MAX_BODY_BYTES = 4 * 1024 * 1024;

    private final JudgeService judge;
    private final String model;
    private final BooleanSupplier available;
    private final byte[] key;
    private HttpServer server;
    private ExecutorService requests;

    public LlmServer(JudgeService judge, String model, BooleanSupplier available, String key) {
        this.judge = judge;
        this.model = model;
        this.available = available;
        this.key = key.getBytes(StandardCharsets.UTF_8);
    }

    public void start(String host, int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(host, port), 0);
        server.createContext("/", this::handle);
        requests = Executors.newFixedThreadPool(8);
        server.setExecutor(requests);
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void stop() {
        server.stop(0);
        requests.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            try {
                route(exchange);
            } catch (JsonProcessingException e) {
                error(exchange, 400, "INVALID_INPUT", "요청 JSON 형식이 맞지 않습니다.");
            } catch (IllegalArgumentException e) {
                error(exchange, 400, "INVALID_INPUT", e.getMessage());
            } catch (IOException e) {
                throw e;
            } catch (RuntimeException e) {
                e.printStackTrace();
                error(exchange, 500, "INTERNAL_ERROR", "서버 오류가 발생했습니다.");
            }
        }
    }

    private void route(HttpExchange exchange) throws IOException {
        if (!authorized(exchange)) {
            error(exchange, 401, "UNAUTHORIZED", "내부 API 키가 없거나 틀렸습니다.");
            return;
        }
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        if (path.equals("/internal/judge") && method.equals("POST")) {
            byte[] body = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
            if (body.length > MAX_BODY_BYTES) {
                exchange.getRequestBody().transferTo(OutputStream.nullOutputStream()); // 다 받아야 클라이언트가 응답을 읽는다.
                error(exchange, 413, "FILE_TOO_LARGE", "요청이 너무 큽니다.");
                return;
            }
            send(exchange, 200, judge.judge(StructuredLlm.MAPPER.readValue(body, JudgeRequest.class)));
        } else if (path.equals("/internal/health") && method.equals("GET")) {
            boolean up = available.getAsBoolean();
            send(exchange, up ? 200 : 503, Map.of("status", up ? "UP" : "DOWN", "model", model));
        } else {
            error(exchange, 404, "NOT_FOUND", "없는 주소입니다.");
        }
    }

    private boolean authorized(HttpExchange exchange) {
        String given = exchange.getRequestHeaders().getFirst("X-Internal-Key");
        return given != null && MessageDigest.isEqual(key, given.getBytes(StandardCharsets.UTF_8));
    }

    private static void error(HttpExchange exchange, int status, String error, String message) throws IOException {
        send(exchange, status, Map.of("error", error, "message", message));
    }

    private static void send(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] json = StructuredLlm.MAPPER.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(status, json.length);
        exchange.getResponseBody().write(json);
    }

    public static void main(String[] args) throws IOException {
        String key = System.getenv("SR_INTERNAL_KEY");
        if (key == null || key.isBlank()) {
            System.err.println("환경 변수 SR_INTERNAL_KEY를 설정하세요.");
            System.exit(1);
        }
        String host = System.getenv().getOrDefault("SR_LLM_HOST", "127.0.0.1");
        int port = Integer.parseInt(System.getenv().getOrDefault("SR_LLM_PORT", "8081"));
        String ollama = System.getenv().getOrDefault("OLLAMA_URL", "http://localhost:11434");

        OllamaClient client = new OllamaClient(ollama, OllamaClient.DEFAULT_MODEL, Duration.ofMinutes(2));
        try {
            client.warmUp();
        } catch (LlmException e) {
            System.err.println("모델을 미리 올리지 못했습니다. /internal/health로 확인하세요: " + e.getMessage());
        }
        LlmServer server = new LlmServer(new JudgeService(client, client.model(), JudgeService.TIME_LIMIT),
                client.model(), client::available, key);
        server.start(host, port);
        System.out.println("LLM 서버 시작: http://" + host + ":" + port + " (모델 " + client.model() + ")");
    }
}
