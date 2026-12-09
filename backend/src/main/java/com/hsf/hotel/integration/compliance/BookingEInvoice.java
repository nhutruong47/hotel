package com.hsf.hotel.integration.compliance;

import com.hsf.hotel.booking.model.Booking;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "booking_einvoices")
public class BookingEInvoice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false, unique = true)
    private Booking booking;

    @Column(nullable = false, length = 32)
    private String provider;

    @Column(name = "invoice_number", length = 64)
    private String invoiceNumber;

    @Column(name = "lookup_code", length = 128)
    private String lookupCode;

    @Column(name = "pdf_url", length = 1024)
    private String pdfUrl;

    @Column(name = "tax_code", length = 64)
    private String taxCode;

    @Column(name = "company_name", length = 255)
    private String companyName;

    @Column(name = "company_address", length = 500)
    private String companyAddress;

    @Column(name = "buyer_email", length = 255)
    private String buyerEmail;

    @Column(name = "total_amount", nullable = false, precision = 12, scale = 0)
    private BigDecimal totalAmount;

    @Column(name = "vat_amount", nullable = false, precision = 12, scale = 0)
    private BigDecimal vatAmount = BigDecimal.ZERO;

    @Column(nullable = false, length = 32)
    private String status = "PENDING";

    @Column(name = "issued_at")
    private LocalDateTime issuedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public BookingEInvoice() {}

    public Long getId() { return id; }
    public Booking getBooking() { return booking; }
    public String getProvider() { return provider; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public String getLookupCode() { return lookupCode; }
    public String getPdfUrl() { return pdfUrl; }
    public String getTaxCode() { return taxCode; }
    public String getCompanyName() { return companyName; }
    public String getCompanyAddress() { return companyAddress; }
    public String getBuyerEmail() { return buyerEmail; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public BigDecimal getVatAmount() { return vatAmount; }
    public String getStatus() { return status; }
    public LocalDateTime getIssuedAt() { return issuedAt; }

    public void setBooking(Booking booking) { this.booking = booking; }
    public void setProvider(String provider) { this.provider = provider; }
    public void setInvoiceNumber(String invoiceNumber) { this.invoiceNumber = invoiceNumber; }
    public void setLookupCode(String lookupCode) { this.lookupCode = lookupCode; }
    public void setPdfUrl(String pdfUrl) { this.pdfUrl = pdfUrl; }
    public void setTaxCode(String taxCode) { this.taxCode = taxCode; }
    public void setCompanyName(String companyName) { this.companyName = companyName; }
    public void setCompanyAddress(String companyAddress) { this.companyAddress = companyAddress; }
    public void setBuyerEmail(String buyerEmail) { this.buyerEmail = buyerEmail; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public void setVatAmount(BigDecimal vatAmount) { this.vatAmount = vatAmount; }
    public void setStatus(String status) { this.status = status; }
    public void setIssuedAt(LocalDateTime issuedAt) { this.issuedAt = issuedAt; }
}
