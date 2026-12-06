package secureview.action.validation;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import secureview.action.validation.SuggestionValidator.Warning;

/** Provisional local HTTP contract; replace codec after team agreement. */
public final class StaticAnalyzerAdapter implements SuggestionValidator.Analyzer {
    private final URI endpoint;
    private final String key;
    private final Duration timeout;
    private final HttpClient client;
    private static final String ID = "[A-Za-z0-9_.:/-]{1,256}";
    private static final Pattern ITEM = Pattern.compile("\\{\\s*\"rule\"\\s*:\\s*\"("+ID+")\"\\s*,\\s*\"fingerprint\"\\s*:\\s*\"("+ID+")\"\\s*\\}");
    private static final Pattern ENVELOPE = Pattern.compile("\\s*\\{\\s*\"complete\"\\s*:\\s*true\\s*,\\s*\"warnings\"\\s*:\\s*\\[(.*)\\]\\s*\\}\\s*", Pattern.DOTALL);
    public StaticAnalyzerAdapter(URI endpoint, String key, Duration timeout) {
        if (!"http".equals(endpoint.getScheme()) || !Set.of("127.0.0.1", "localhost", "[::1]").contains(endpoint.getHost()) || endpoint.getUserInfo()!=null || !"/internal/analyze".equals(endpoint.getPath()) || endpoint.getQuery()!=null || endpoint.getFragment()!=null) throw new IllegalArgumentException("local endpoint required");
        if (key == null || key.isBlank() || timeout.isNegative() || timeout.isZero()) throw new IllegalArgumentException("configuration");
        this.endpoint=endpoint; this.key=key; this.timeout=timeout;
        client=HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build();
    }
    static String quote(String s) {
        StringBuilder b=new StringBuilder("\"");
        for(char c:s.toCharArray()) { if(c=='"'||c=='\\') b.append('\\').append(c); else if(c<32 || c>126) b.append(String.format("\\u%04x",(int)c)); else b.append(c); }
        return b.append('"').toString();
    }
    public Set<Warning> scan(String path,String source) throws Exception {
        if(source.length()>100000 || path.length()>1024) throw new IOException("input limit");
        String json="{\"path\":"+quote(path)+",\"source\":"+quote(source)+"}";
        var request=HttpRequest.newBuilder(endpoint).timeout(timeout).header("X-Internal-Key",key).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build();
        var response=client.send(request,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if(response.statusCode()!=200 || response.body().length()>1000000) throw new IOException("analysis response rejected");
        var envelope=ENVELOPE.matcher(response.body());
        if(!envelope.matches()) throw new IOException("incomplete or malformed analysis");
        String rest=envelope.group(1).strip();
        Set<Warning> result=new HashSet<>();
        while(!rest.isEmpty()) {
            var item=ITEM.matcher(rest);
            if(!item.lookingAt() || !result.add(new Warning(item.group(1),item.group(2)))) throw new IOException("invalid warning");
            rest=rest.substring(item.end()).strip();
            if(rest.isEmpty()) break;
            if(!rest.startsWith(",")) throw new IOException("invalid separator");
            rest=rest.substring(1).strip();
            if(rest.isEmpty()) throw new IOException("trailing comma");
        }
        return Set.copyOf(result);
    }
}
