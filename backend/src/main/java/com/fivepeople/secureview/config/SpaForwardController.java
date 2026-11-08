package com.fivepeople.secureview.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 화면(Vue)을 빌드해서 이 서버 하나로 같이 띄울 때 필요하다.
 * /review/abc 같은 화면 주소로 바로 들어오거나 새로고침해도 index.html을 돌려줘서
 * Vue가 주소에 맞는 화면을 그리게 한다. (/api/** 는 해당 없음)
 */
@Controller
public class SpaForwardController {

    @GetMapping({"/login", "/signup", "/review", "/review/**", "/learn/**"})
    public String forward() {
        return "forward:/index.html";
    }
}
