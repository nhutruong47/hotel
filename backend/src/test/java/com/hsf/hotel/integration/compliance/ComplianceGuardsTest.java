package com.hsf.hotel.integration.compliance;

import com.hsf.hotel.booking.model.Booking;
import com.hsf.hotel.booking.model.BookingStatus;
import com.hsf.hotel.booking.repository.BookingRepository;
import com.hsf.hotel.exception.ApiException;
import com.hsf.hotel.integration.common.IntegrationSandboxPolicy;
import com.hsf.hotel.user.model.User;
import com.hsf.hotel.user.model.UserRole;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** ADR-0013: no VAT invoice for unpaid bookings, no sandbox invoices/eKYC in production. */
class ComplianceGuardsTest {

    private EInvoiceService invoices;
    private EkycService ekyc;
    private BookingRepository bookings;
    private HttpSession session;
    private Booking booking;

    @BeforeEach
    void setUp() {
        invoices = mock(EInvoiceService.class);
        ekyc = mock(EkycService.class);
        bookings = mock(BookingRepository.class);
        session = mock(HttpSession.class);
        User guest = new User();
        guest.setId(3);
        guest.setRole(UserRole.USER);
        when(session.getAttribute("user")).thenReturn(guest);
        booking = new Booking();
        booking.setId(12);
        booking.setUser(guest);
        booking.setTotalPrice(new BigDecimal("3000000"));
        when(bookings.findById(12)).thenReturn(Optional.of(booking));
    }

    private ComplianceApi api(boolean sandbox) {
        return new ComplianceApi(invoices, mock(BookingEInvoiceRepository.class), ekyc,
                mock(GuestEkycRecordRepository.class), bookings, new IntegrationSandboxPolicy(sandbox));
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(status));
    }

    @Test
    void unpaidBookingGetsNoInvoice() {
        booking.setStatus(BookingStatus.PENDING_PAYMENT);
        var req = new ComplianceApi.IssueEInvoiceRequest(null, null, null, null);
        assertStatus(() -> api(true).issueEInvoice(12, req, session), HttpStatus.CONFLICT);
        verify(invoices, never()).issueInvoice(any(), any(), any(), any(), any());
    }

    @Test
    void sandboxInvoicesAndEkycAreRefusedInProduction() throws Exception {
        booking.setStatus(BookingStatus.PAID);
        when(invoices.isRealProviderEnabled()).thenReturn(false);
        when(ekyc.isRealProviderEnabled()).thenReturn(false);
        var req = new ComplianceApi.IssueEInvoiceRequest(null, null, null, null);

        assertStatus(() -> api(false).issueEInvoice(12, req, session), HttpStatus.SERVICE_UNAVAILABLE);
        assertStatus(() -> {
            try {
                api(false).submitEkyc(12, "CCCD", null, "A", "079095012345", "VN", session);
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        }, HttpStatus.SERVICE_UNAVAILABLE);
        verify(invoices, never()).issueInvoice(any(), any(), any(), any(), any());
        verify(ekyc, never()).verifyDocument(any(), any(), any(), any(), any(), any());
    }
}
