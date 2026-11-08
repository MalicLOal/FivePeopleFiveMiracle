package com.fivepeople.secureview.config;

import com.fivepeople.secureview.common.ErrorCode;
import com.fivepeople.secureview.common.ErrorResponse;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

import java.io.IOException;

/**
 * 보안 설정 한곳 모음.
 *  - 로그인: 세션 쿠키 방식 (API 명세 "공통 규칙 > 인증")
 *  - CSRF: XSRF-TOKEN 쿠키 → X-XSRF-TOKEN 헤더 (Vue/React 같은 화면용 spa 방식)
 *  - 로그인 없이 부를 수 있는 API: 회원가입, 로그인, CSRF 쿠키, 학습 콘텐츠
 *  - 나머지 /api/** 는 로그인 필요. 안 했으면 401 JSON
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   SecurityContextRepository securityContextRepository) throws Exception {
        http
            .csrf(csrf -> csrf
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse()) // 화면 JS가 읽을 수 있는 XSRF-TOKEN 쿠키
                .spa())
            .securityContext(sc -> sc.securityContextRepository(securityContextRepository))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.POST, "/api/auth/signup", "/api/auth/login").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/learn/**").permitAll()
                .requestMatchers("/api/**").authenticated()
                .anyRequest().permitAll())        // 화면 파일(HTML, JS, CSS)은 누구나
            .formLogin(form -> form.disable())     // 기본 로그인 페이지 대신 우리 JSON API 사용
            .httpBasic(basic -> basic.disable())
            .logout(logout -> logout
                .logoutUrl("/api/auth/logout")     // POST + CSRF 헤더 필요
                .logoutSuccessHandler((req, res, a) -> res.setStatus(HttpServletResponse.SC_NO_CONTENT)))
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((req, res, e) -> writeError(res, ErrorCode.UNAUTHORIZED))
                .accessDeniedHandler((req, res, e) -> writeError(res, ErrorCode.FORBIDDEN)));
        return http.build();
    }

    /** 비밀번호는 BCrypt 해시로만 저장 */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** 로그인할 때 아이디·비밀번호를 확인하는 부품 */
    @Bean
    public AuthenticationManager authenticationManager(UserDetailsService userDetailsService,
                                                       PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    /** 로그인 정보를 세션(HttpSession)에 저장하고 꺼내는 부품 */
    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    private static void writeError(HttpServletResponse res, ErrorCode code) throws IOException {
        res.setStatus(code.status().value());
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write(ErrorResponse.of(code, code.defaultMessage()).toJson());
    }
}
