package com.example.autocase.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface OtpChallengeRepository extends JpaRepository<OtpChallenge, UUID> {

    Optional<OtpChallenge> findFirstByEmailIgnoreCaseAndConsumedFalseOrderByCreatedAtDesc(String email);

    @Modifying
    @Query("UPDATE OtpChallenge o SET o.consumed = true WHERE o.email = LOWER(:email) AND o.consumed = false")
    void consumeAllForEmail(@Param("email") String email);

    long countByEmailIgnoreCaseAndCreatedAtAfter(String email, LocalDateTime after);
}
