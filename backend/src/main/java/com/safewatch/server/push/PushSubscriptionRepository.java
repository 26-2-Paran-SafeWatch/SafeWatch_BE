package com.safewatch.server.push;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PushSubscriptionRepository extends JpaRepository<PushSubscription, UUID> {

    Optional<PushSubscription> findByEndpoint(String endpoint);

    List<PushSubscription> findByUserId(UUID userId);

    /** 로그아웃 — 내 등록만 지운다. */
    @Transactional
    long deleteByEndpointAndUserId(String endpoint, UUID userId);
}
