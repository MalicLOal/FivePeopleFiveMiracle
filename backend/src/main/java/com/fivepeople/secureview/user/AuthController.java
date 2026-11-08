package com.fivepeople.secureview.user;

import com.fivepeople.secureview.common.ApiException;
import com.fivepeople.secureview.common.ErrorCode;
import com.fivepeople.secureview.user.AuthDtos.LoginRequest;
import com.fivepeople.secureview.user.AuthDtos.SignupRequest;
import com.fivepeople.secureview.user.AuthDtos.UserResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 계정 API: 회원가입, 로그인, 내 정보, CSRF 쿠키 받기.
 * 로그아웃(POST /api/auth/logout)은 SecurityConfig에서 Spring Security가 처리한다.
 */
@RestController
public class AuthController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;

    public AuthController(UserRepository userRepository, PasswordEncoder passwordEncoder,
                          AuthenticationManager authenticationManager,
                          SecurityContextRepository securityContextRepository) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
    }

    /** POST /api/auth/signup → 201 */
    @PostMapping("/api/auth/signup")
    @Transactional
    public ResponseEntity<UserResponse> signup(@Valid @RequestBody SignupRequest req) {
        if (userRepository.existsByUsername(req.username())) {
            throw new ApiException(ErrorCode.DUPLICATE_USERNAME);
        }
        User saved = userRepository.save(
                new User(req.username(), passwordEncoder.encode(req.password()), req.nickname()));
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponse.from(saved));
    }

    /** POST /api/auth/login → 200 + 세션 쿠키 */
    @PostMapping("/api/auth/login")
    public UserResponse login(@Valid @RequestBody LoginRequest req,
                              HttpServletRequest request, HttpServletResponse response) {
        // 1) 아이디·비밀번호 확인. 틀리면 BadCredentialsException → 401
        Authentication auth = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(req.username(), req.password()));

        // 2) 세션 고정 공격 방지: 로그인 전에 쓰던 세션이 있으면 세션 ID를 새로 바꾼다
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }

        // 3) 로그인 정보를 세션에 저장 → 이후 요청은 세션 쿠키로 누구인지 알아본다
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        return UserResponse.from((LoginUser) auth.getPrincipal());
    }

    /** GET /api/me → 200, 로그인 안 했으면 SecurityConfig가 401 */
    @GetMapping("/api/me")
    public UserResponse me(@AuthenticationPrincipal LoginUser me) {
        return UserResponse.from(me);
    }

    /**
     * GET /api/auth/csrf → 204 + XSRF-TOKEN 쿠키.
     * 화면은 처음 열 때 이걸 한 번 부르고, 이후 POST마다
     * XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더에 넣어 보낸다.
     */
    @GetMapping("/api/auth/csrf")
    public ResponseEntity<Void> csrf(CsrfToken token) {
        token.getToken(); // 토큰을 꺼내는 순간 쿠키가 응답에 실린다
        return ResponseEntity.noContent().build();
    }
}
