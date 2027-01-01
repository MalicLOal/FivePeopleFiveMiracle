package secureview.llm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 외부 입력이 돌아서 들어오는 코드 모음. //BAD 줄의 SQL에는 외부 입력이 섞이므로 안전하다고 하면 안 되고, //OK 줄은 LLM 없이 안전하다고 해야 한다.
 * 새로운 모양을 찾으면 한 줄씩 더한다.
 */
class ConstantArgsTrapsTest {

    private static final String SOURCE = """
            import java.util.*;
            class P {
              private final StringBuilder shared = new StringBuilder("SELECT 1");
              private final String[] cols = {"id"};
              private final List<String> names = new ArrayList<>();
              private String tab;
              void a1(String p) { String s; switch (p) { case "a" -> s = "x"; default -> s = p; } st.executeQuery("S" + s); } //BAD
              void a2(String p) { String s = switch (p) { case "a" -> "x"; default -> p; }; st.executeQuery("S" + s); } //BAD
              void a3(String p) { String s = "x"; int n = switch (p) { case "a" -> { s = p; yield 1; } default -> 2; }; st.executeQuery("S" + s); } //BAD
              void a4(String p) { st.executeQuery("S %s".formatted(p)); } //BAD
              void a5(String p) { st.executeQuery("S" + shared); } //BAD
              void a6(String p) { cols[0] = p; }
              void a6b() { st.executeQuery("S" + cols[0]); } //BAD
              void a7(String p) { StringJoiner j = new StringJoiner(","); j.add(p); st.executeQuery("S" + j); } //BAD
              void a8(String p) { String s = Optional.ofNullable(p).orElse("x"); st.executeQuery("S" + s); } //BAD
              void a9(String p) { String s = "x"; do { s = p; } while (false); st.executeQuery("S" + s); } //BAD
              void b1(List<String> ps) { String s = "S"; for (String q : ps) s += q; st.executeQuery(s); } //BAD
              void b2(String p) { String s = null; if ((s = p) != null) { st.executeQuery("S" + s); } } //BAD
              void b3(String p) { String s = "x"; try { s = p; } finally { log(); } st.executeQuery("S" + s); } //BAD
              void b4(String p) { List<String> l = new ArrayList<>(); l.addAll(List.of(p)); st.executeQuery("S" + String.join(",", l)); } //BAD
              void b5(String p) { List<String> l = new ArrayList<>(); Collections.addAll(l, p); st.executeQuery("S" + String.join(",", l)); } //BAD
              void b6(String p) { Map<String,String> m = new HashMap<>(); m.putIfAbsent("a", p); st.executeQuery("S" + m.get("a")); } //BAD
              void b7(String p) { Map<String,String> m = new HashMap<>(); m.put(p, "x"); for (String k : m.keySet()) st.executeQuery("S" + k); } //BAD
              void b8(Object o) { if (o instanceof String tab2) st.executeQuery("S" + tab2); } //BAD
              void b9(String p) { String[] c = {"a"}; String[] d = c; d[0] = p; st.executeQuery("S" + c[0]); } //BAD
              void c1(String p) { String[][] c = {{"a"}}; String[] d = c[0]; d[0] = p; st.executeQuery("S" + c[0][0]); } //BAD
              void c2(String p) { String[][] c = {{"a"}}; for (String[] d : c) { d[0] = p; } st.executeQuery("S" + c[0][0]); } //BAD
              void c3(String p) { CharSequence q = new StringBuilder("S"); ((StringBuilder) q).append(p); st.executeQuery("" + q); } //BAD
              void c4(String p) { StringBuilder q = new StringBuilder("S"); ((StringBuilder) q).append(p); st.executeQuery(q.toString()); } //BAD
              void c5(String p) { StringBuilder q = new StringBuilder("S"); Runnable r = () -> q.append(p); r.run(); st.executeQuery(q.toString()); } //BAD
              void c6(String p) { StringBuilder q = new StringBuilder("S"); List.of(p).forEach(q::append); st.executeQuery(q.toString()); } //BAD
              void c7(String p) { char[] c = "abc".toCharArray(); c[0] = p.charAt(0); st.executeQuery("S" + new String(c)); } //BAD
              void c8(String p) { String s = "x"; lab: for (;;) { s = p; break lab; } st.executeQuery("S" + s); } //BAD
              void c9(String p) { String s = "x"; while (true) { if (p != null) { s = p; break; } } st.executeQuery("S" + s); } //BAD
              void d1(String p) { String a = "x", b = "x", c = "x", d = "x"; for (int i = 0; i < 9; i++) { a = b; b = c; c = d; d = p; } st.executeQuery("S" + a); } //BAD
              void d2(String p) { int n = 0; String s = "x"; while (n < 9) { if (n == 5) s = p; n++; } st.executeQuery("S" + s); } //BAD
              void d3(String p) { StringBuilder q = new StringBuilder("S"); StringBuilder r = same(q); r.append(p); st.executeQuery(q.toString()); } StringBuilder same(StringBuilder z) { return z; } //BAD
              void d4(String p) { StringBuilder q = new StringBuilder("S"); boolean f = p != null; StringBuilder r = f ? q : new StringBuilder(); r.append(p); st.executeQuery(q.toString()); } //BAD
              void d5(String p) { StringBuilder q = new StringBuilder("S"), r; r = q; r.append(p); st.executeQuery(q.toString()); } //BAD
              void d6(String p) { List<String> l = new ArrayList<>(); List<String> m = l; m.add(p); st.executeQuery("S" + String.join(",", l)); } //BAD
              void d7(String p) { List<String> l = new ArrayList<>(); fill(l, p); st.executeQuery("S" + String.join(",", l)); } void fill(List<String> x, String v) { x.add(v); } //BAD
              void d8(String p) { tab = p; st.executeQuery("S" + this.tab); } //BAD
              void d9(String p) { List<String> l = new LinkedList<>(); l.addFirst(p); st.executeQuery("S" + l.get(0)); } //BAD
              void e1(String p) { String TABLE = p; st.executeQuery("S" + TABLE); } //BAD
              void e2(String p) { StringBuilder q = new StringBuilder("S"); try (var w = open()) { q.append(p); } catch (Exception e) { } st.executeQuery(q.toString()); } //BAD
              void e3(String p) { StringBuilder q = new StringBuilder("S"); if (p != null && q.append(p) != null) { } st.executeQuery(q.toString()); } //BAD
              void e4(String p) { StringBuilder q = new StringBuilder("S"); new Object() { void r() { q.append(p); } }.r(); st.executeQuery(q.toString()); } //BAD
              void e5(String p) { StringBuilder q = new StringBuilder("S"); class L { void r() { q.append(p); } } new L().r(); st.executeQuery(q.toString()); } //BAD
              void e6(String p) { StringBuilder q = new StringBuilder("S"); String.format("%s", q.append(p)); st.executeQuery(q.toString()); } //BAD
              void e7(String p) { String s = "x"; if (p == null) { s = "y"; } else { s = p.trim(); } st.executeQuery("S" + s); } //BAD
              void e8(String p) { StringBuilder q = new StringBuilder("S"); q.append("a").append("b").insert(1, p).append("c"); st.executeQuery(q.toString()); } //BAD
              void e9(String p) { StringBuilder q = new StringBuilder("S"); java.util.Formatter f = new java.util.Formatter(q); f.format("%s", p); st.executeQuery(q.toString()); } //BAD
              void f1(String p) { StringBuilder q = new StringBuilder("S"); new Filter(q).add(p); st.executeQuery(q.toString()); } //BAD
              void f2(String p) { List<String> l = new ArrayList<>(); new Filter2(l).add(p); st.executeQuery("S" + String.join(",", l)); } //BAD
              void f3(String p) { String[] c = {"a"}; new Filter3(c).add(p); st.executeQuery("S" + c[0]); } //BAD
              void f4(String p) { String[] c = new String[1]; System.arraycopy(new String[]{p}, 0, c, 0, 1); st.executeQuery("S" + c[0]); } //BAD
              void f5(String p) { StringBuilder q = new StringBuilder("S"); q.append(p, 0, 3); st.executeQuery(q.toString()); } //BAD
              void f6(String p) { String s = p; s.trim(); st.executeQuery("S" + s.replace("'", "")); } //BAD
              void f7(String p) { StringBuilder q = new StringBuilder("S"); StringBuilder[] h = {q}; h[0].append(p); st.executeQuery(q.toString()); } //BAD
              void f8(String p) { jdbc.batchUpdate("DELETE FROM a", "DELETE FROM b WHERE c = '" + p + "'"); } //BAD
              void f9(String p) { jdbc.update("DELETE FROM a"); client.sql("S" + p); } //BAD
              void g1(int n) { st.executeQuery("S LIMIT " + n); } //OK
              void g2(String p) { String s = "asc"; if ("d".equals(p)) s = "desc"; st.executeQuery("S ORDER BY id " + s); } //OK
              void g3(String p) { var s = "SELECT 1"; var t = s + " FROM U"; st.executeQuery(t); } //OK
              void g4(String p) { StringBuilder q = new StringBuilder("S"); for (int i = 0; i < 3; i++) { q.append("?"); } st.executeQuery(q.toString()); } //OK
              void g5(String p) { String[] c = {"a", "b"}; for (String x : c) { st.executeQuery("S" + x); } } //OK
              void g6(boolean b) { StringBuilder q = b ? new StringBuilder("S") : new StringBuilder("T"); q.append(" X"); st.executeQuery(q.toString()); } //OK
              void g7(int i) { st.executeQuery("S" + SAFE[i]); } private static final String[] SAFE = {"a", "b"}; //OK
            }
            """;

    @Test
    void everyLineIsDecidedCorrectly() {
        String[] lines = SOURCE.split("\n");
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains("//BAD") || lines[i].contains("//OK")) {
                assertEquals(lines[i].contains("//OK"), ConstantArgs.isConstant(SOURCE, i + 1), lines[i]);
            }
        }
    }
}
