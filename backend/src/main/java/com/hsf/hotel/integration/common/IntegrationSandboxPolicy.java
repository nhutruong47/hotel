package com.hsf.hotel.integration.common;

import com.hsf.hotel.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Decides whether an unconfigured integration may fall back to its sandbox/mock
 * behaviour (ADR-0013). Allowed for local development and tests; off in the
 * prod profile, so a guest never receives a fake door PIN, a fake VAT invoice,
 * a fake eKYC verification or a mock payment link.
 */
@Component
public class IntegrationSandboxPolicy {

    private final boolean sandboxEnabled;

    public IntegrationSandboxPolicy(@Value("${app.integrations.sandbox-enabled:true}") boolean sandboxEnabled) {
        this.sandboxEnabled = sandboxEnabled;
    }

    public boolean isSandboxEnabled() {
        return sandboxEnabled;
    }

    /** Throws 503 when {@code integration} is not configured and sandbox mode is off. */
    public void requireConfiguredOrSandbox(boolean configured, String integration) {
        if (!configured && !sandboxEnabled) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "INTEGRATION_NOT_CONFIGURED",
                    integration + " chưa được cấu hình");
        }
    }
}
