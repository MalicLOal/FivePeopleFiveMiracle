import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
/** Loopback-only fixture, not a real static analyzer. */
public final class MockAnalysisServer implements AutoCloseable {
    private final HttpServer server;
    public final AtomicInteger calls=new AtomicInteger();
    public volatile String mode="normal";
    public MockAnalysisServer() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/analyze", x -> {
            try {
                int status=200; String body;
                if(!"test-key".equals(x.getRequestHeaders().getFirst("X-Internal-Key"))) {status=401;body="{}";}
                else if(!"POST".equals(x.getRequestMethod())) {status=405;body="{}";}
                else {
                    calls.incrementAndGet();
                    String request=new String(x.getRequestBody().readNBytes(700000),StandardCharsets.UTF_8);
                    body=switch(mode) {
                        case "error" -> "{}";
                        case "malformed" -> "not json";
                        case "incomplete" -> "{\"complete\":false,\"warnings\":[]}";
                        case "persistent" -> warnings(true);
                        case "slow" -> {try {Thread.sleep(800);} catch(InterruptedException e){Thread.currentThread().interrupt();} yield warnings(false);}
                        default -> warnings(request.contains("= 1"));
                    };
                    if(mode.equals("error")) status=500;
                }
                byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
                x.getResponseHeaders().set("Content-Type","application/json");
                x.sendResponseHeaders(status,bytes.length);x.getResponseBody().write(bytes);
            } finally {x.close();}
        });
        server.start();
    }
    private static String warnings(boolean present){return "{\"complete\":true,\"warnings\":["+(present?"{\"rule\":\"DEMO\",\"fingerprint\":\"stable\"}":"")+"]}";}
    public URI endpoint(){return URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/internal/analyze");}
    public void close(){server.stop(0);}
}
