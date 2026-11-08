package com.fivepeople.secureview;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 웹 서버의 시작점. 이 main 메서드를 실행하면 내장 서버(Tomcat)가 8080 포트로 켜진다.
 */
@SpringBootApplication
public class SecureviewApplication {

    public static void main(String[] args) {
        SpringApplication.run(SecureviewApplication.class, args);
    }
}
