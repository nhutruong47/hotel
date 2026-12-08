package com.hsf.hotel.integration.common;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "external_api_audit_logs", indexes = {
        @Index(name = "idx_ext_audit_provider", columnList = "provider,created_at")
})
public class ExternalApiAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String provider;

    @Column(nullable = false, length = 128)
    private String operation;

    @Column(nullable = false, length = 16)
    private String direction = "OUTBOUND";

    @Column(nullable = false, length = 32)
    private String status;

    private Integer httpStatus;

    @Column(length = 128)
    private String referenceId;

    @Column(length = 500)
    private String summary;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public ExternalApiAuditLog() {}

    public ExternalApiAuditLog(String provider, String operation, String direction,
                               String status, Integer httpStatus, String referenceId, String summary) {
        this.provider = provider;
        this.operation = operation;
        this.direction = direction;
        this.status = status;
        this.httpStatus = httpStatus;
        this.referenceId = referenceId;
        this.summary = summary != null && summary.length() > 500 ? summary.substring(0, 500) : summary;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public String getProvider() { return provider; }
    public String getOperation() { return operation; }
    public String getDirection() { return direction; }
    public String getStatus() { return status; }
    public Integer getHttpStatus() { return httpStatus; }
    public String getReferenceId() { return referenceId; }
    public String getSummary() { return summary; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
