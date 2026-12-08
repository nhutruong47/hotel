package com.hsf.hotel.integration.common;

import com.hsf.hotel.exception.ApiException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ADR-0013: OTA import URLs must not reach internal services (SSRF). Literal IPs avoid DNS in CI. */
class OutboundUrlGuardTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "http://93.184.216.34/calendar.ics",        // plain http
            "file:///etc/passwd",
            "https://127.0.0.1/admin",                  // loopback
            "https://10.0.0.5:5432/",                   // private (Docker/VPS network)
            "https://172.18.0.3/",                      // Docker bridge
            "https://192.168.1.10/",
            "https://169.254.169.254/latest/meta-data", // cloud metadata
            "https://100.64.0.1/",                      // CGNAT
            "https://0.0.0.0/",
            "https://[::1]/",
            "https://[fd00::1]/",                       // IPv6 unique local
            "https://[::ffff:127.0.0.1]/",              // IPv4-mapped loopback
            "https://user:pass@93.184.216.34/cal.ics",  // credentials in URL
            "not a url"
    })
    void rejectsUnsafeUrls(String url) {
        assertThatThrownBy(() -> OutboundUrlGuard.requirePublicHttps(url)).isInstanceOf(ApiException.class);
    }

    @Test
    void acceptsPublicHttpsAddresses() {
        assertThat(OutboundUrlGuard.requirePublicHttps("https://93.184.216.34/ical/abc.ics").getHost())
                .isEqualTo("93.184.216.34");
        assertThat(OutboundUrlGuard.requirePublicHttps("https://[2606:4700::1111]/x.ics")).isNotNull();
    }
}
