package com.pavan.zenith.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

// ============================================================================
// THE FOUR SETTINGS A SERVICE NEEDS TO BECOME A RESOURCE SERVER (Task 2.2).
//
// In a service's application.yml:
//
//   zenith:
//     security:
//       enabled: true
//       jwks-uri: http://localhost:8082/oauth2/jwks   # identity's public keys
//       issuer:   http://localhost:8082               # who must have minted it
//       audience: catalog-service                     # who it must be FOR
//
//   enabled    - the master switch. Absent or false = this module stays
//                completely dormant (that is also how the ordinary
//                integration tests run services without tokens).
//   jwks-uri   - where identity-service publishes its PUBLIC keys. The
//                signature of every incoming token is checked against them.
//   issuer     - the exact value the token's `iss` field must carry: "was
//                this minted by OUR identity-service, not some other
//                system's?" A perfectly valid token from a different
//                authorization server must be worthless here.
//   audience   - the name of THIS service. The token's `aud` field lists
//                which services it was minted for; a token for
//                orders-service must not open catalog-service's door.
//   clock-skew - how far two machines' clocks may disagree before a
//                just-minted token looks "not valid yet". 30 seconds of
//                forgiveness on the TIME checks only - never on the
//                signature.
// ============================================================================
@ConfigurationProperties(prefix = "zenith.security")
public record ZenithSecurityProperties(
    @DefaultValue("false") boolean enabled,
    String jwksUri,
    String issuer,
    String audience,
    @DefaultValue("PT30S") Duration clockSkew) {}
