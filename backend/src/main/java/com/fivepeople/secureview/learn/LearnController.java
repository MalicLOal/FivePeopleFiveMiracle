package com.fivepeople.secureview.learn;

import com.fivepeople.secureview.common.ApiException;
import com.fivepeople.secureview.common.ErrorCode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 학습 API (로그인 없이 조회 가능).
 * 지금은 resources/learn/cwe-{번호}.json 파일 내용을 그대로 돌려준다.
 * CWE가 늘어나면 파일만 추가하면 되고, 많아지면 DB로 옮긴다.
 */
@RestController
public class LearnController {

    @GetMapping("/api/learn/cwe/{cweId}")
    public ResponseEntity<String> cwe(@PathVariable int cweId) throws IOException {
        ClassPathResource resource = new ClassPathResource("learn/cwe-" + cweId + ".json");
        if (!resource.exists()) {
            throw new ApiException(ErrorCode.NOT_FOUND, "아직 준비되지 않은 학습 콘텐츠입니다.");
        }
        String json = resource.getContentAsString(StandardCharsets.UTF_8);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(json);
    }
}
