package com.hsf.hotel.integration.common;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ExternalApiAuditLogRepository extends JpaRepository<ExternalApiAuditLog, Long> {
    List<ExternalApiAuditLog> findTop50ByOrderByCreatedAtDesc();
    List<ExternalApiAuditLog> findTop50ByProviderOrderByCreatedAtDesc(String provider);
}
