package com.hsf.hotel.integration.compliance;

import com.hsf.hotel.booking.model.Booking;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "guest_ekyc_records")
public class GuestEkycRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false)
    private Booking booking;

    @Column(name = "document_type", nullable = false, length = 32)
    private String documentType;

    @Column(name = "full_name", length = 255)
    private String fullName;

    @Column(name = "id_number_masked", nullable = false, length = 64)
    private String idNumberMasked;

    @Column(length = 64)
    private String nationality;

    @Column(name = "date_of_birth", length = 32)
    private String dateOfBirth;

    @Column(nullable = false, length = 32)
    private String provider;

    @Column(name = "provider_ref", length = 128)
    private String providerRef;

    @Column(name = "confidence_score")
    private Double confidenceScore;

    @Column(name = "verified_at", nullable = false)
    private LocalDateTime verifiedAt = LocalDateTime.now();

    public GuestEkycRecord() {}

    public Long getId() { return id; }
    public Booking getBooking() { return booking; }
    public String getDocumentType() { return documentType; }
    public String getFullName() { return fullName; }
    public String getIdNumberMasked() { return idNumberMasked; }
    public String getNationality() { return nationality; }
    public String getDateOfBirth() { return dateOfBirth; }
    public String getProvider() { return provider; }
    public String getProviderRef() { return providerRef; }
    public Double getConfidenceScore() { return confidenceScore; }
    public LocalDateTime getVerifiedAt() { return verifiedAt; }

    public void setBooking(Booking booking) { this.booking = booking; }
    public void setDocumentType(String documentType) { this.documentType = documentType; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public void setIdNumberMasked(String idNumberMasked) { this.idNumberMasked = idNumberMasked; }
    public void setNationality(String nationality) { this.nationality = nationality; }
    public void setDateOfBirth(String dateOfBirth) { this.dateOfBirth = dateOfBirth; }
    public void setProvider(String provider) { this.provider = provider; }
    public void setProviderRef(String providerRef) { this.providerRef = providerRef; }
    public void setConfidenceScore(Double confidenceScore) { this.confidenceScore = confidenceScore; }
}
