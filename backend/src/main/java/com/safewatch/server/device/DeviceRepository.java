package com.safewatch.server.device;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeviceRepository extends JpaRepository<Device, UUID> {

    Optional<Device> findByCode(String code);

    /** 내 장치 목록. 먼저 등록한 것부터. */
    List<Device> findByOwnerUserIdOrderByRegisteredAtAsc(UUID ownerUserId);
}
