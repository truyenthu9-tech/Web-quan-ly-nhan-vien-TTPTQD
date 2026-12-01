package vn.ptqd.auth;

import java.time.*;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.stereotype.Component;

@Component
class Tokens {
    private final NimbusJwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final long lifetime;
    Tokens(@Value("${JWT_SECRET}") String encoded, @Value("${ACCESS_TOKEN_SECONDS:900}") long lifetime) {
        byte[] bytes = Base64.getDecoder().decode(encoded);
        if (bytes.length < 32 || lifetime <= 0) throw new IllegalArgumentException("JWT configuration");
        var key = new SecretKeySpec(bytes, "HmacSHA256");
        encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer("ptqd-auth"),
            new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains("ptqd-api"))));
        this.lifetime = lifetime;
    }
    Jwt issue(UUID account, UUID session, String role, long version, Instant sessionEnd) {
        Instant now = Instant.now();
        Instant end = now.plusSeconds(lifetime);
        if (sessionEnd.isBefore(end)) end = sessionEnd;
        if (!end.isAfter(now)) throw Fault.unauthorized();
        var claims = JwtClaimsSet.builder().issuer("ptqd-auth").audience(List.of("ptqd-api"))
            .subject(account.toString()).issuedAt(now).expiresAt(end).claim("sid",session.toString())
            .claim("role",role).claim("av",version).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims));
    }
    Jwt decode(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            if (jwt.getExpiresAt() == null || !jwt.getExpiresAt().isAfter(Instant.now())) throw Fault.unauthorized();
            return jwt;
        } catch (JwtException | IllegalArgumentException e) { throw Fault.unauthorized(); }
    }
}
