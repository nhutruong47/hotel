package com.hsf.hotel.integration.common;

import com.hsf.hotel.config.ErrorCodes;
import com.hsf.hotel.exception.ApiException;
import org.springframework.http.HttpStatus;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

/**
 * SSRF guard for URLs that users type in and the server then fetches (OTA iCal
 * import, ADR-0013). Only https URLs whose host resolves exclusively to public
 * addresses are accepted, so a manager cannot point the backend at
 * PostgreSQL/Redis/RabbitMQ, the Docker network or a cloud metadata endpoint.
 *
 * <p>Residual risk: DNS can change between this check and the fetch (rebinding).
 * The check is repeated right before every fetch and redirects are not followed.</p>
 */
public final class OutboundUrlGuard {

    private OutboundUrlGuard() {}

    public static URI requirePublicHttps(String raw) {
        if (raw == null || raw.isBlank()) {
            throw reject("URL không được để trống");
        }
        URI uri;
        try {
            uri = URI.create(raw.trim());
        } catch (IllegalArgumentException e) {
            throw reject("URL không hợp lệ");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw reject("Chỉ chấp nhận URL https");
        }
        if (uri.getRawUserInfo() != null) {
            throw reject("URL không được chứa thông tin đăng nhập");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw reject("URL thiếu tên máy chủ");
        }
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw reject("Không phân giải được tên máy chủ " + host);
        }
        for (InetAddress address : addresses) {
            if (!isPublic(address)) {
                throw reject("URL trỏ tới địa chỉ nội bộ, không được phép");
            }
        }
        return uri;
    }

    static boolean isPublic(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) {
            return false;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet4Address) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            if (first == 0) return false;                                   // 0.0.0.0/8
            if (first == 100 && second >= 64 && second <= 127) return false; // 100.64.0.0/10 CGNAT
            if (first == 192 && second == 0 && (b[2] & 0xff) == 0) return false; // 192.0.0.0/24
            if (first == 198 && (second == 18 || second == 19)) return false;    // 198.18.0.0/15
            if (first >= 240) return false;                                  // reserved + broadcast
            return true;
        }
        if (a instanceof Inet6Address) {
            int first = b[0] & 0xff;
            if ((first & 0xfe) == 0xfc) return false;                        // fc00::/7 unique local
            if (first == 0x20 && (b[1] & 0xff) == 0x01 && (b[2] & 0xff) == 0x0d && (b[3] & 0xff) == 0xb8) {
                return false;                                                // 2001:db8::/32 documentation
            }
            boolean v4Mapped = true;                                         // ::ffff:a.b.c.d
            for (int i = 0; i < 10; i++) v4Mapped &= b[i] == 0;
            if (v4Mapped && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff) {
                try {
                    return isPublic(InetAddress.getByAddress(new byte[]{b[12], b[13], b[14], b[15]}));
                } catch (UnknownHostException e) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static ApiException reject(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCodes.BAD_REQUEST, message);
    }
}
