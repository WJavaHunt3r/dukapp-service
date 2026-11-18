package com.ktk.dukappservice.security;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface TvLoginRequestRepository extends JpaRepository<TvLoginRequest, Long> {

    Optional<TvLoginRequest> findByUserCode(String userCode);

    Optional<TvLoginRequest> findBySecretHash(String secretHash);

    long countByExpiresAtAfter(Instant now);

    boolean existsByUserCode(String userCode);

    @Modifying
    @Transactional
    int deleteByExpiresAtBefore(Instant now);
}
