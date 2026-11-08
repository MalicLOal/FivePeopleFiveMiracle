package com.fivepeople.secureview.user;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * 로그인한 사용자 정보. 세션에 저장되고,
 * 컨트롤러에서 @AuthenticationPrincipal LoginUser me 로 꺼내 쓴다.
 */
public class LoginUser implements UserDetails, Serializable {

    private final UUID id;
    private final String username;
    private final String nickname;
    private final String passwordHash;

    public LoginUser(User user) {
        this.id = user.getId();
        this.username = user.getUsername();
        this.nickname = user.getNickname();
        this.passwordHash = user.getPasswordHash();
    }

    public UUID getId() { return id; }
    public String getNickname() { return nickname; }

    @Override public String getUsername() { return username; }
    @Override public String getPassword() { return passwordHash; }
    @Override public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_USER"));
    }
}
