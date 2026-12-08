package com.hsf.hotel.integration.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ExternalApiAuditService {

    private static final Logger log = LoggerFactory.getLogger(ExternalApiAuditService.class);
    private final ExternalApiAuditLogRepository repository;

    public ExternalApiAuditService(ExternalApiAuditLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String provider, String operation, String direction,
                       String status, Integer httpStatus, String referenceId, String summary) {
        try {
            repository.save(new ExternalApiAuditLog(
                    provider, operation, direction, status, httpStatus, referenceId, summary));
        } catch (Exception e) {
            log.debug("Could not persist external API audit log for {}/{}: {}", provider, operation, e.getMessage());
        }
    }
}
