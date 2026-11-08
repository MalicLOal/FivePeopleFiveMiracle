package com.fivepeople.secureview;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import jakarta.servlet.http.Cookie;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * API 명세대로 동작하는지 처음부터 끝까지 확인하는 테스트.
 * 회원가입 → 로그인 → 업로드 → 진행 상황 → 결과 → 상세 → 내 기록 → 로그아웃
 * 그리고 보안 규칙(로그인 필요, CSRF, 남의 작업 404)을 확인한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiFlowTest {

    private static final String VULNERABLE_JAVA = """
            import java.sql.*;

            public class UserDao {
                private Connection conn;

                public ResultSet findUser(String id) throws SQLException {
                    Statement st = conn.createStatement();
                    String sql = "SELECT * FROM users WHERE id = '" + id + "'";
                    return st.executeQuery(sql);
                }
            }
            """;

    @Autowired
    MockMvc mvc;

    @Test
    void 전체_흐름_회원가입부터_결과_조회까지() throws Exception {
        String username = uniqueName();
        signup(username);
        MockHttpSession session = login(username);

        // 내 정보
        mvc.perform(get("/api/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(username))
                .andExpect(jsonPath("$.nickname").value("민재"));

        // ① 업로드 → 202
        MvcResult upload = mvc.perform(multipart("/api/analyses")
                        .file(javaFile("UserDao.java", VULNERABLE_JAVA)).session(session).with(csrf()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andReturn();
        String jobId = extract(upload, "jobId");

        // ② 진행 상황이 DONE이 될 때까지 기다리기 (가짜 파이프라인, 대기 0ms)
        waitUntilDone(jobId, session);

        // ③ 결과 목록
        MvcResult result = mvc.perform(get("/api/analyses/" + jobId).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fileName").value("UserDao.java"))
                .andExpect(jsonPath("$.summary.high").value(1))
                .andExpect(jsonPath("$.findings[0].cwe").value("CWE-89"))
                .andExpect(jsonPath("$.findings[0].line").value(8))
                .andExpect(jsonPath("$.findings[0].verdict").value("TRUE_POSITIVE"))
                .andReturn();
        String findingId = extract(result, "findingId");

        // ④ 상세
        mvc.perform(get("/api/analyses/" + jobId + "/findings/" + findingId).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.function.name").value("findUser"))
                .andExpect(jsonPath("$.function.startLine").value(6))
                .andExpect(jsonPath("$.function.endLine").value(10))
                .andExpect(jsonPath("$.llm.evidenceLines[0]").value(8))
                .andExpect(jsonPath("$.learnMore.url").value("/learn/cwe/89"));

        // ⑤ 내 기록
        mvc.perform(get("/api/analyses").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].jobId").value(jobId))
                .andExpect(jsonPath("$.items[0].trueFindings").value(1));

        // 로그아웃 → 204, 이후 내 정보는 401
        mvc.perform(post("/api/auth/logout").session(session).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/me").session(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 남의_작업은_404() throws Exception {
        String owner = uniqueName();
        signup(owner);
        MockHttpSession ownerSession = login(owner);
        MvcResult upload = mvc.perform(multipart("/api/analyses")
                        .file(javaFile("A.java", VULNERABLE_JAVA)).session(ownerSession).with(csrf()))
                .andExpect(status().isAccepted()).andReturn();
        String jobId = extract(upload, "jobId");

        String other = uniqueName();
        signup(other);
        MockHttpSession otherSession = login(other);

        mvc.perform(get("/api/analyses/" + jobId).session(otherSession))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
        mvc.perform(get("/api/analyses/" + jobId + "/status").session(otherSession))
                .andExpect(status().isNotFound());
    }

    @Test
    void 로그인_안하면_401() throws Exception {
        mvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
        mvc.perform(get("/api/analyses/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void CSRF_토큰_없으면_403() throws Exception {
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson(uniqueName())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("FORBIDDEN"));
    }

    @Test
    void CSRF_쿠키_발급() throws Exception {
        mvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isNoContent())
                .andExpect(cookie().exists("XSRF-TOKEN"));
    }

    @Test
    void 회원가입_검증과_중복() throws Exception {
        String username = uniqueName();
        signup(username);
        mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson(username)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("DUPLICATE_USERNAME"));
        mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"AB\",\"password\":\"short\",\"nickname\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_INPUT"));
    }

    @Test
    void 비밀번호_틀리면_401() throws Exception {
        String username = uniqueName();
        signup(username);
        mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"wrongpass1\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("아이디 또는 비밀번호가 올바르지 않습니다."));
    }

    @Test
    void java가_아닌_파일은_400() throws Exception {
        String username = uniqueName();
        signup(username);
        MockHttpSession session = login(username);
        mvc.perform(multipart("/api/analyses")
                        .file(new MockMultipartFile("file", "a.txt", "text/plain", "hi".getBytes()))
                        .session(session).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_FILE_TYPE"));
    }

    @Test
    void 학습_콘텐츠는_로그인_없이() throws Exception {
        mvc.perform(get("/api/learn/cwe/89"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("SQL 인젝션"));
        mvc.perform(get("/api/learn/cwe/999"))
                .andExpect(status().isNotFound());
    }

    /**
     * 실제 화면과 똑같이 CSRF를 처리한다:
     * GET /api/auth/csrf 로 XSRF-TOKEN 쿠키를 받고, 그 값을 X-XSRF-TOKEN 헤더에 넣어 보낸다.
     */
    private RequestPostProcessor csrf() {
        return request -> {
            try {
                Cookie cookie = mvc.perform(get("/api/auth/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
                assertThat(cookie).isNotNull();
                Cookie[] existing = request.getCookies();
                Cookie[] merged = existing == null ? new Cookie[]{cookie}
                        : java.util.stream.Stream.concat(java.util.Arrays.stream(existing), java.util.stream.Stream.of(cookie)).toArray(Cookie[]::new);
                request.setCookies(merged);
                request.addHeader("X-XSRF-TOKEN", cookie.getValue());
                return request;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
    }

    // ---------- 도우미 ----------

    private void signup(String username) throws Exception {
        mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson(username)))
                .andExpect(status().isCreated());
    }

    private MockHttpSession login(String username) throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(post("/api/auth/login").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isOk());
        return session;
    }

    private void waitUntilDone(String jobId, MockHttpSession session) throws Exception {
        for (int i = 0; i < 50; i++) {
            MvcResult r = mvc.perform(get("/api/analyses/" + jobId + "/status").session(session))
                    .andExpect(status().isOk()).andReturn();
            String s = extract(r, "status");
            if (s.equals("DONE")) return;
            assertThat(s).isNotEqualTo("FAILED");
            Thread.sleep(100);
        }
        throw new AssertionError("분석이 5초 안에 끝나지 않음");
    }

    private static String signupJson(String username) {
        return "{\"username\":\"" + username + "\",\"password\":\"password123\",\"nickname\":\"민재\"}";
    }

    private static MockMultipartFile javaFile(String name, String content) {
        return new MockMultipartFile("file", name, "text/x-java", content.getBytes(StandardCharsets.UTF_8));
    }

    private static String uniqueName() {
        return "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    /** JSON 응답에서 처음 나오는 "필드":"값" 을 꺼낸다 (테스트용 간단 파서) */
    private static String extract(MvcResult r, String field) throws Exception {
        String body = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("\"" + field + "\":\"([^\"]+)\"").matcher(body);
        if (!m.find()) throw new AssertionError(field + " 없음: " + body);
        return m.group(1);
    }
}
