package com.hsf.hotel.integration.oauth;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface UserOAuthIdentityRepository extends JpaRepository<UserOAuthIdentity, Long> {
    Optional<UserOAuthIdentity> findByProviderAndProviderUserId(String provider, String providerUserId);
}
