package secureview.action.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SARIF 2.1.0 파일을 읽어 {@link StaticFinding} 목록으로 바꾼다.
 *
 * <p>SARIF는 정적 분석 결과를 담는 공통 형식이다. Semgrep({@code --sarif}), CodeQL, PMD, SpotBugs 모두 낼 수 있다.
 * 도구마다 CWE와 심각도를 적는 자리가 조금씩 달라서 아래 순서로 찾는다.
 * <ul>
 *   <li>CWE: 규칙의 {@code properties.tags}, {@code properties.cwe}, 결과의 {@code properties} 안 문자열에서
 *       "CWE-89" 또는 "external/cwe/cwe-089" 모양</li>
 *   <li>심각도: 규칙의 {@code properties.security-severity}(숫자) → 결과의 {@code level} → 규칙의 기본 level</li>
 * </ul>
 * CWE를 찾지 못한 경고는 LLM 서버가 판정할 수 없어서 버리고, 버린 수를 {@link Result#withoutCwe()}로 알려 준다.
 */
public final class SarifReader {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern CWE = Pattern.compile("(?i)\\bcwe[-/_ ]?0*(\\d{1,6})\\b");

    /** @param findings 읽은 경고 / @param withoutCwe CWE가 없어 버린 수 / @param tools 결과에 나온 도구 이름 */
    public record Result(List<StaticFinding> findings, int withoutCwe, List<String> tools) {
    }

    private final Path workspace;

    /** @param workspace 저장소를 checkout한 폴더. SARIF에 절대 경로가 있으면 이 폴더 기준 상대 경로로 바꾼다 */
    public SarifReader(Path workspace) {
        this.workspace = workspace.toAbsolutePath().normalize();
    }

    public Result read(Path sarifFile) throws IOException {
        return parse(JSON.readTree(Files.readString(sarifFile, StandardCharsets.UTF_8)));
    }

    Result parse(JsonNode root) {
        List<StaticFinding> out = new ArrayList<>();
        Set<String> tools = new LinkedHashSet<>();
        int withoutCwe = 0;
        for (JsonNode run : root.path("runs")) {
            JsonNode driver = run.path("tool").path("driver");
            String tool = driver.path("name").asText("unknown");
            tools.add(tool);
            Map<String, JsonNode> rules = new HashMap<>();
            for (JsonNode rule : driver.path("rules")) {
                rules.put(rule.path("id").asText(), rule);
            }
            JsonNode ruleList = driver.path("rules");
            for (JsonNode result : run.path("results")) {
                String ruleId = result.path("ruleId").asText("");
                JsonNode rule = rules.get(ruleId);
                if (rule == null && result.path("ruleIndex").isInt()) {
                    rule = ruleList.path(result.path("ruleIndex").asInt());
                }
                if (rule == null) {
                    rule = JSON.missingNode();
                }
                String cwe = findCwe(rule, result);
                if (cwe == null) {
                    withoutCwe++;
                    continue;
                }
                for (JsonNode loc : result.path("locations")) {
                    JsonNode physical = loc.path("physicalLocation");
                    String path = relativize(physical.path("artifactLocation").path("uri").asText(""));
                    int line = physical.path("region").path("startLine").asInt(0);
                    if (path.isEmpty() || line < 1) {
                        continue;
                    }
                    out.add(new StaticFinding(
                            id(tool, ruleId, path, line),
                            tool,
                            ruleId,
                            cwe,
                            severity(rule, result),
                            title(rule, ruleId, cwe),
                            result.path("message").path("text").asText(""),
                            path,
                            line));
                    break; // 첫 위치만 쓴다. 나머지는 같은 경고의 다른 표시 위치다
                }
            }
        }
        return new Result(out, withoutCwe, List.copyOf(tools));
    }

    static String findCwe(JsonNode rule, JsonNode result) {
        List<JsonNode> places = List.of(
                rule.path("properties").path("tags"),
                rule.path("properties").path("cwe"),
                result.path("properties").path("tags"),
                result.path("properties").path("cwe"),
                result.path("taxa"));
        for (JsonNode place : places) {
            String found = cweIn(place);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static String cweIn(JsonNode node) {
        if (node.isTextual()) {
            Matcher m = CWE.matcher(node.asText());
            return m.find() ? "CWE-" + Integer.parseInt(m.group(1)) : null;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                String found = cweIn(child);
                if (found != null) {
                    return found;
                }
            }
        }
        if (node.isObject()) {
            String found = cweIn(node.path("id"));
            return found != null ? found : cweIn(node.path("toolComponent").path("name"));
        }
        return null;
    }

    static String severity(JsonNode rule, JsonNode result) {
        JsonNode score = rule.path("properties").path("security-severity");
        if (!score.isMissingNode()) {
            try {
                double s = Double.parseDouble(score.asText());
                return s >= 7.0 ? "HIGH" : s >= 4.0 ? "MEDIUM" : "LOW";
            } catch (NumberFormatException ignored) {
                // 숫자가 아니면 level로 판단
            }
        }
        String level = result.path("level").asText(rule.path("defaultConfiguration").path("level").asText("warning"));
        return switch (level) {
            case "error" -> "HIGH";
            case "note", "none" -> "LOW";
            default -> "MEDIUM";
        };
    }

    /** 댓글 제목에 쓰는 쉬운 이름. 도구가 준 짧은 설명이 "Semgrep Finding: 규칙ID"처럼 뜻이 없으면 CWE로 이름을 붙인다 */
    private static final Map<String, String> CWE_NAMES = Map.of(
            "CWE-89", "SQL 삽입 (SQL Injection)",
            "CWE-78", "운영체제 명령어 삽입 (Command Injection)",
            "CWE-22", "경로 조작 (Path Traversal)",
            "CWE-79", "크로스 사이트 스크립팅 (XSS)",
            "CWE-798", "코드에 박아 둔 비밀번호·키 (Hard-coded Credentials)");

    static String title(JsonNode rule, String ruleId, String cwe) {
        String s = rule.path("shortDescription").path("text").asText("");
        boolean meaningless = s.isBlank() || s.startsWith("Semgrep Finding") || s.equals(ruleId) || s.endsWith(ruleId);
        if (meaningless && CWE_NAMES.containsKey(cwe)) {
            return CWE_NAMES.get(cwe);
        }
        if (meaningless) {
            s = rule.path("name").asText(ruleId);
        }
        return s.length() > 120 ? s.substring(0, 120) + "…" : s;
    }

    /** "file:///home/runner/work/x/x/src/A.java", "./src/A.java" 같은 모양을 "src/A.java"로 */
    String relativize(String uri) {
        String u = uri;
        if (u.startsWith("file://")) {
            u = u.substring("file://".length());
        }
        u = u.replace('\\', '/');
        String ws = workspace.toString().replace('\\', '/');
        if (!ws.endsWith("/")) {
            ws = ws + "/";
        }
        if (u.startsWith(ws)) {
            u = u.substring(ws.length());
        }
        while (u.startsWith("./")) {
            u = u.substring(2);
        }
        return u;
    }

    private static String id(String tool, String ruleId, String path, int line) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest((tool + "\n" + ruleId + "\n" + path + "\n" + line).getBytes(StandardCharsets.UTF_8));
            return "sarif-" + HexFormat.of().formatHex(h, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
