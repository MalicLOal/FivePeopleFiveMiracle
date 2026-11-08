package com.fivepeople.secureview.user;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * users 테이블 조회용. 메서드 이름만 적으면 Spring Data JPA가 SQL을 대신 만들어준다.
 * (문자열을 이어 붙인 SQL을 쓰지 않으므로 SQL 인젝션 걱정이 없다)
 */
public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByUsername(String username);

    boolean existsByUsername(String username);
}
