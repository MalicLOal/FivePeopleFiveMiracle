package secureview.llm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 숫자 타입 값에는 SQL이나 명령을 넣을 수 없다. */
class ConstantArgsNumberTest {

    private static boolean sql(String params, String body) {
        String source = "class A {\n void f(" + params + ") throws Exception {\n" + body + "\n }\n}";
        int line = source.substring(0, source.indexOf("executeQuery")).split("\n", -1).length;
        return ConstantArgs.isConstant(source, line, 89);
    }

    @Test
    void 숫자_매개변수만_이어_붙이면_안전하다() {
        assertTrue(sql("java.sql.Statement st, int no, int size",
                "st.executeQuery(\"SELECT * FROM t LIMIT \" + size + \" OFFSET \" + no * size);"));
        assertTrue(sql("java.sql.Statement st, final Long id", "st.executeQuery(\"SELECT * FROM t WHERE id = \" + id);"));
    }

    @Test
    void 숫자로_바꾼_지역_변수도_안전하다() {
        assertTrue(sql("java.sql.Statement st, String raw",
                "int id = Integer.parseInt(raw);\nst.executeQuery(\"SELECT * FROM t WHERE id = \" + id);"));
    }

    @Test
    void 문자열이_하나라도_섞이면_안전하다고_하지_않는다() {
        assertFalse(sql("java.sql.Statement st, int no, String name",
                "st.executeQuery(\"SELECT * FROM t WHERE n = '\" + name + \"' LIMIT \" + no);"));
        assertFalse(sql("java.sql.Statement st, String id", "st.executeQuery(\"SELECT * FROM t WHERE id = \" + id);"));
    }

    @Test
    void 숫자가_아닌_타입은_안전하다고_하지_않는다() {
        assertFalse(sql("java.sql.Statement st, char[] id", "st.executeQuery(\"SELECT \" + id);"));
        assertFalse(sql("java.sql.Statement st, int[] ids", "st.executeQuery(\"SELECT \" + ids);"));
        assertFalse(sql("java.sql.Statement st, Object id", "st.executeQuery(\"SELECT \" + id);"));
    }

    @Test
    void 형식이_정해진_타입과_같은_파일의_enum도_안전하다() {
        assertTrue(sql("java.sql.Statement st, java.time.LocalDate day", "st.executeQuery(\"SELECT '\" + day + \"'\");"));
        assertTrue(sql("java.sql.Statement st, String raw",
                "UUID id = UUID.fromString(raw);\nst.executeQuery(\"SELECT '\" + id + \"'\");"));
        assertTrue(sql("java.sql.Statement st, Sort sort", "st.executeQuery(\"SELECT 1 ORDER BY \" + sort.name());\n }\n enum Sort { A, B }\n void g() {"));
        assertFalse(sql("java.sql.Statement st, Sort sort", "st.executeQuery(\"SELECT 1 ORDER BY \" + sort.name());"),
                "다른 파일의 Sort는 enum인지 알 수 없다");
    }

    @Test
    void 물음표만_반복해_이어_붙인_IN_절은_안전하다() {
        assertTrue(sql("java.sql.Statement st, java.util.List<String> names",
                "String marks = String.join(\",\", Collections.nCopies(names.size(), \"?\"));\nst.executeQuery(\"SELECT 1 IN (\" + marks + \")\");"));
        assertFalse(sql("java.sql.Statement st, String name",
                "String marks = String.join(\",\", Collections.nCopies(3, name));\nst.executeQuery(\"SELECT 1 IN (\" + marks + \")\");"));
    }

    @Test
    void 람다_매개변수가_같은_이름을_가려도_안전하다고_하지_않는다() {
        assertFalse(sql("java.sql.Statement st, int id, java.util.List<String> names",
                "names.forEach(id2 -> { try { st.executeQuery(\"SELECT \" + id2); } catch (Exception e) { } });"));
    }
}
