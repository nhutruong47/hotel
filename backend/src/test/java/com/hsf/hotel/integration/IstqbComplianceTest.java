package com.hsf.hotel.integration;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.integration.common.ExternalApiAuditService;
import com.hsf.hotel.integration.compliance.EkycService;
import com.hsf.hotel.integration.messaging.ZaloZnsService;
import com.hsf.hotel.integration.ota.ExternalCalendarBlock;
import com.hsf.hotel.integration.ota.ExternalCalendarBlockRepository;
import com.hsf.hotel.integration.ota.OtaCalendarSyncService;
import com.hsf.hotel.integration.ota.RoomExternalCalendar;
import com.hsf.hotel.integration.ota.RoomExternalCalendarRepository;
import com.hsf.hotel.integration.payment.VnPayService;
import com.hsf.hotel.integration.smartlock.BookingAccessCode;
import com.hsf.hotel.integration.smartlock.BookingAccessCodeRepository;
import com.hsf.hotel.integration.smartlock.SmartLockService;
import com.hsf.hotel.room.model.Room;
import com.hsf.hotel.room.repository.RoomRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * ISTQB CTFL v4.0 Black-Box Test Design verification suite:
 * - Equivalence Partitioning (EP)
 * - Boundary Value Analysis (BVA)
 * - Decision Table Testing (DT)
 * - State Transition Testing (ST)
 */
@DisplayName("ISTQB Black-Box & State-Transition Verification Suite")
class IstqbComplianceTest {

    @Nested
    @DisplayName("1. Boundary Value Analysis (BVA) — eKYC ID Masking")
    class EkycMaskingBvaTests {

        @ParameterizedTest(name = "BVA len={0}: input=''{1}'' -> expected=''{2}''")
        @CsvSource({
                "0, '', ****",
                "1, '1', ****",
                "3, '123', ****",
                "4, '1234', ****",
                "5, '12345', *2345",
                "9, '123456789', *****6789",
                "12, '079095012345', ********2345"
        })
        void masksBoundariesAroundFourVisibleTrailingDigits(int len, String input, String expected) {
            assertThat(EkycService.maskIdNumber(input)).isEqualTo(expected);
        }

        @Test
        void nullAndBlankInputsReturnSafeMask() {
            assertThat(EkycService.maskIdNumber(null)).isEqualTo("****");
            assertThat(EkycService.maskIdNumber("   ")).isEqualTo("****");
        }
    }

    @Nested
    @DisplayName("2. Equivalence Partitioning (EP) — Zalo Vietnam Phone Normalization")
    class ZaloPhoneEpTests {

        @ParameterizedTest(name = "EP input=''{0}'' -> expected=''{1}''")
        @CsvSource({
                "0901234567, 84901234567",
                "0901-234-567, 84901234567",
                "+84 912 345 678, 84912345678",
                "84988777666, 84988777666",
                "0283812345, 84283812345"
        })
        void validPartitionsNormalizeTo84Prefix(String raw, String expected) {
            assertThat(ZaloZnsService.normalizeVietnamPhone(raw)).isEqualTo(expected);
        }

        @Test
        void invalidPartitionsReturnNull() {
            assertThat(ZaloZnsService.normalizeVietnamPhone(null)).isNull();
            assertThat(ZaloZnsService.normalizeVietnamPhone("")).isNull();
            assertThat(ZaloZnsService.normalizeVietnamPhone("---abc---")).isNull();
        }
    }

    @Nested
    @DisplayName("3. Decision Table Testing — VNPay IPN Signature Guard")
    class VnPayDecisionTableTests {

        @Test
        void decisionTableCombinations() {
            ExternalApiAuditService audit = Mockito.mock(ExternalApiAuditService.class);
            // Rule 1: Unconfigured gateway -> always reject
            VnPayService unconfigured = new VnPayService("", "", "https://sandbox.vnpayment.vn", "http://localhost:5173", audit);
            assertThat(unconfigured.verifyIpnSignature(Map.of("vnp_SecureHash", "abc"))).isFalse();

            // Rule 2: Configured, missing hash -> reject
            VnPayService configured = new VnPayService("TMN1", "SECRET1", "https://sandbox.vnpayment.vn", "http://localhost:5173", audit);
            assertThat(configured.verifyIpnSignature(Map.of("vnp_Amount", "10000000"))).isFalse();

            // Rule 3: Configured, tampered hash -> reject
            assertThat(configured.verifyIpnSignature(Map.of(
                    "vnp_Amount", "10000000",
                    "vnp_SecureHash", "deadbeef"))).isFalse();

            // Rule 4: Configured, null params -> reject
            assertThat(configured.verifyIpnSignature(null)).isFalse();
        }
    }

    @Nested
    @DisplayName("4. State Transition Testing — Smart Lock PIN Lifecycle (NONE -> ACTIVE -> REVOKED)")
    class SmartLockStateTransitionTests {

        @Test
        void transitionsFromProvisionToActiveAndThenRevoked() {
            BookingAccessCodeRepository repo = Mockito.mock(BookingAccessCodeRepository.class);
            ExternalApiAuditService audit = Mockito.mock(ExternalApiAuditService.class);
            when(repo.findByBookingIdAndStatus(101, "ACTIVE")).thenReturn(List.of());
            when(repo.save(any(BookingAccessCode.class))).thenAnswer(inv -> inv.getArgument(0));

            SmartLockService svc = new SmartLockService("mock", "", "", "https://euapi.ttlock.com", repo, audit,
                    new com.hsf.hotel.integration.common.IntegrationSandboxPolicy(true));

            Room room = new Room();
            room.setId(5);
            room.setRoomNumber("VILLA-05");
            Booking booking = new Booking();
            booking.setId(101);
            booking.setRoom(room);
            booking.setStatus(BookingStatus.PAID);
            booking.setTotalPrice(new BigDecimal("5000000"));
            booking.setCheckInDate(LocalDate.of(2026, 12, 20));
            booking.setCheckOutDate(LocalDate.of(2026, 12, 22));

            // Transition 1: NONE -> ACTIVE
            BookingAccessCode active = svc.provisionForBooking(booking);
            assertThat(active.getStatus()).isEqualTo("ACTIVE");
            assertThat(active.getPinCode()).matches("\\d{6}");
            assertThat(active.getValidFrom()).isEqualTo(LocalDate.of(2026, 12, 20).atTime(14, 0));
            assertThat(active.getValidTo()).isEqualTo(LocalDate.of(2026, 12, 22).atTime(12, 0));

            // Transition 2: ACTIVE -> REVOKED (on cancellation)
            when(repo.findByBookingIdAndStatus(101, "ACTIVE")).thenReturn(List.of(active));
            int revoked = svc.revokeForBooking(101);
            assertThat(revoked).isEqualTo(1);
            assertThat(active.getStatus()).isEqualTo("REVOKED");
            assertThat(active.getRevokedAt()).isNotNull();
        }
    }

    @Nested
    @DisplayName("5. Equivalence & Boundary Testing — OTA iCal RFC 5545 Import/Export")
    class OtaIcalTests {

        @Test
        void importsValidVeventsAndSkipsMalformedBlocks() {
            RoomExternalCalendarRepository calRepo = Mockito.mock(RoomExternalCalendarRepository.class);
            ExternalCalendarBlockRepository blockRepo = Mockito.mock(ExternalCalendarBlockRepository.class);
            BookingRepository bookingRepo = Mockito.mock(BookingRepository.class);
            RoomRepository roomRepo = Mockito.mock(RoomRepository.class);
            ExternalApiAuditService audit = Mockito.mock(ExternalApiAuditService.class);

            when(blockRepo.findByRoomIdAndExternalUid(any(), any())).thenReturn(Optional.empty());
            when(blockRepo.save(any(ExternalCalendarBlock.class))).thenAnswer(inv -> inv.getArgument(0));

            OtaCalendarSyncService svc = new OtaCalendarSyncService(calRepo, blockRepo, bookingRepo, roomRepo, audit);
            Room room = new Room();
            room.setId(9);
            RoomExternalCalendar cal = new RoomExternalCalendar(room, "AIRBNB", "https://airbnb.example/cal.ics");

            String ics = """
                    BEGIN:VCALENDAR
                    VERSION:2.0
                    BEGIN:VEVENT
                    UID:airbnb-001@airbnb.com
                    DTSTART;VALUE=DATE:20261224
                    DTEND;VALUE=DATE:20261226
                    SUMMARY:Airbnb Reserved
                    END:VEVENT
                    BEGIN:VEVENT
                    UID:malformed-no-start@airbnb.com
                    SUMMARY:Invalid Event
                    END:VEVENT
                    END:VCALENDAR
                    """;

            int imported = svc.importIcalContent(cal, ics);
            assertThat(imported).isEqualTo(1);
        }
    }
}
