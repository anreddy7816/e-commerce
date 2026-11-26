package com.foodstore.common.security;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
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
import org.springframework.util.StringUtils;

/** RS256 signing keys plus one decoder per audience (customer / admin). */
@Configuration
public class JwtKeyConfig {

    private static final Logger log = LoggerFactory.getLogger(JwtKeyConfig.class);

    private final RSAPublicKey publicKey;
    private final RSAPrivateKey privateKey;
    private final SecurityProperties props;

    public JwtKeyConfig(SecurityProperties props) {
        this.props = props;
        if (StringUtils.hasText(props.jwtPrivateKey()) && StringUtils.hasText(props.jwtPublicKey())) {
            this.privateKey = parsePrivate(props.jwtPrivateKey());
            this.publicKey = parsePublic(props.jwtPublicKey());
        } else if (props.requireConfiguredKeys()) {
            throw new IllegalStateException(
                    "APP_SECURITY_JWT_PRIVATE_KEY / APP_SECURITY_JWT_PUBLIC_KEY must be set in this environment");
        } else {
            log.warn("No JWT keys configured: generating an ephemeral RSA key. Sessions end on restart. "
                    + "Never use this in production.");
            KeyPair pair = generate();
            this.privateKey = (RSAPrivateKey) pair.getPrivate();
            this.publicKey = (RSAPublicKey) pair.getPublic();
        }
    }

    @Bean
    JwtEncoder jwtEncoder() {
        RSAKey jwk = new RSAKey.Builder(publicKey).privateKey(privateKey).keyID("fs-1").build();
        JWKSource<SecurityContext> source = new ImmutableJWKSet<>(new JWKSet(jwk));
        return new NimbusJwtEncoder(source);
    }

    @Bean
    @Primary
    JwtDecoder customerJwtDecoder() {
        return decoderFor(JwtClaims.AUD_CUSTOMER);
    }

    @Bean
    JwtDecoder adminJwtDecoder() {
        return decoderFor(JwtClaims.AUD_ADMIN);
    }

    private JwtDecoder decoderFor(String audience) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(publicKey).build();
        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> {
            List<String> aud = jwt.getAudience();
            return aud != null && aud.contains(audience)
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Wrong audience", null));
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(props.issuer()), audienceValidator));
        return decoder;
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            return gen.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] pemBody(String pem) {
        String body = pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\\\n", "").replaceAll("\\s", "");
        return Base64.getDecoder().decode(body);
    }

    private static RSAPrivateKey parsePrivate(String pem) {
        try {
            return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pemBody(pem)));
        } catch (Exception e) {
            throw new IllegalStateException("Invalid JWT private key (expected PKCS#8 PEM)", e);
        }
    }

    private static RSAPublicKey parsePublic(String pem) {
        try {
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(pemBody(pem)));
        } catch (Exception e) {
            throw new IllegalStateException("Invalid JWT public key (expected X.509 PEM)", e);
        }
    }
}
