package com.pavan.zenith.identity.config;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

// ============================================================================
// THE JWT SIGNING KEYS (Task 2.1, Steps 4-5).
//
// Step 4: the key pair lives in a keystore file (made with `keytool`, never
// in git, path+password from the environment). Same file every start, so the
// kid is stable and tokens survive restarts.
//
// Step 5: ROTATION. key-aliases is a comma list:
//
//   key-aliases: zenith-jwt-2,zenith-jwt
//                ^^^^^^^^^^^^ first = THE SIGNER. Loaded with its private
//                             half; every new token is signed with it.
//                ^^^^^^^^^^ the rest = RETIRED. Loaded as PUBLIC half only;
//                             published at /oauth2/jwks so tokens signed
//                             before the switch still verify, but unable to
//                             sign anything (no private key in memory).
//
// Why the signer is picked automatically: the token encoder only accepts a
// key that HAS a private half. Exactly one key here does.
//
// No keystore file? The service still boots, on a throwaway key, with a
// loud warning. Good for a fresh clone and CI; wrong for anything real.
// ============================================================================
@Configuration
public class JwtKeyConfig {

  private static final Logger log = LoggerFactory.getLogger(JwtKeyConfig.class);

  @Bean
  JWKSource<SecurityContext> jwkSource(
      @Value("${zenith.jwt.keystore-path}") final String path,
      @Value("${zenith.jwt.keystore-password}") final String password,
      @Value("${zenith.jwt.key-aliases}") final String aliases)
      throws Exception {
    if (!Files.exists(Path.of(path))) {
      log.warn(
          "No keystore at '{}' - running on a THROWAWAY key: every token dies at the next "
              + "restart. Create a real one (docs/local-setup.md).",
          path);
      return new ImmutableJWKSet<>(new JWKSet(throwawayKey()));
    }

    final List<String> names =
        Arrays.stream(aliases.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    final List<JWK> keys = new ArrayList<>();
    final RSAKey signer = loadRsaKey(path, password, names.get(0));
    keys.add(signer);
    for (final String retired : names.subList(1, names.size())) {
      keys.add(loadPublicOnly(path, password, retired));
    }
    log.info(
        "JWT signing key: kid={} (alias '{}'); retired keys still published: {}",
        signer.getKeyID(),
        names.get(0),
        names.size() - 1);
    return new ImmutableJWKSet<>(new JWKSet(keys));
  }

  // The encoder turns claims into a signed token. With ONE key it picks it
  // by itself; with two (the rotation overlap) it refuses to guess - we saw
  // it fail with "multiple keys for the signing algorithm". This selector
  // settles it: sign with the key that HAS a private half. Retired keys are
  // public-only, so exactly one key ever qualifies.
  @Bean
  JwtEncoder jwtEncoder(final JWKSource<SecurityContext> jwkSource) {
    final NimbusJwtEncoder encoder = new NimbusJwtEncoder(jwkSource);
    encoder.setJwkSelector(candidates ->
        candidates.stream()
            .filter(JWK::isPrivate)
            .findFirst()
            .orElseThrow(
                () -> new IllegalStateException("no signing key with a private half loaded")));
    return encoder;
  }

  // The decoder is the encoder's mirror (Step 7): it CHECKS tokens instead
  // of making them. Signature against the published keys, then the standard
  // claim checks (exp not passed, ...), then OUR extra check: the deny-list.
  // A token whose id was written there by logout is refused even though its
  // signature is fine and its exp is still in the future.
  @Bean
  JwtDecoder jwtDecoder(final JWKSource<SecurityContext> jwkSource, final TokenDenyList denyList) {
    final DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
    processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, jwkSource));
    // claim checking is Spring's job (the validators below), not Nimbus's
    processor.setJWTClaimsSetVerifier((claims, context) -> {});
    final NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);

    final OAuth2TokenValidator<Jwt> notOnTheDenyList =
        token ->
            denyList.isDenied(token.getId())
                ? OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "token was revoked by logout", null))
                : OAuth2TokenValidatorResult.success();
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(), notOnTheDenyList));
    return decoder;
  }

  // Opens the keystore and takes out the FULL key pair under the given name.
  // This is the only key that can sign. Package-visible for the tests.
  static RSAKey loadRsaKey(final String path, final String password, final String alias)
      throws Exception {
    final KeyStore keyStore = openKeystore(path, password);
    final RSAPrivateKey privateKey = (RSAPrivateKey) keyStore.getKey(alias, password.toCharArray());
    if (privateKey == null) {
      throw new IllegalStateException(
          "keystore " + path + " has no key named '" + alias + "' - check JWT_KEY_ALIASES");
    }
    final RSAPublicKey publicKey = (RSAPublicKey) keyStore.getCertificate(alias).getPublicKey();
    return new RSAKey.Builder(publicKey)
        .privateKey(privateKey)
        // kid = SHA-256 fingerprint of the public key. Not random: the same
        // key always gets the same id.
        .keyIDFromThumbprint()
        .build();
  }

  // Takes out ONLY the public half of a retired key. It can verify old
  // tokens but can never sign a new one - the private half stays in the
  // file, unloaded.
  static RSAKey loadPublicOnly(final String path, final String password, final String alias)
      throws Exception {
    final Certificate certificate = openKeystore(path, password).getCertificate(alias);
    if (certificate == null) {
      throw new IllegalStateException(
          "keystore " + path + " has no key named '" + alias + "' - check JWT_KEY_ALIASES");
    }
    return new RSAKey.Builder((RSAPublicKey) certificate.getPublicKey())
        .keyIDFromThumbprint()
        .build();
  }

  private static KeyStore openKeystore(final String path, final String password) throws Exception {
    final KeyStore keyStore = KeyStore.getInstance("PKCS12");
    try (InputStream in = Files.newInputStream(Path.of(path))) {
      keyStore.load(in, password.toCharArray());
    }
    return keyStore;
  }

  private static RSAKey throwawayKey() throws Exception {
    final KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(2048);
    final KeyPair pair = generator.generateKeyPair();
    return new RSAKey.Builder((RSAPublicKey) pair.getPublic())
        .privateKey((RSAPrivateKey) pair.getPrivate())
        .keyIDFromThumbprint()
        .build();
  }
}
