package com.foodstore.auth.application;

import com.foodstore.auth.domain.RefreshToken;
import com.foodstore.auth.domain.User;
import com.foodstore.auth.infra.RefreshTokenRepository;
import com.foodstore.auth.infra.UserRepository;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.persistence.Uuids;
import com.foodstore.common.security.JwtClaims;
import com.foodstore.common.security.SecurityProperties;
import com.foodstore.common.util.Hashing;
import com.foodstore.common.web.ClientInfo;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues access tokens (RS256 JWT) and opaque refresh tokens, and rotates refresh tokens with reuse
 * detection. Package-private API: controllers go through {@link AuthService}.
 */
@Service
class TokenService {

    private static final Logger log = LoggerFactory.getLogger(TokenService.class);

    /** Two tabs refreshing at the same moment: the loser is rejected but the family survives. */
    private static final Duration CONCURRENT_REFRESH_GRACE = Duration.ofSeconds(10);

    private final JwtEncoder jwtEncoder;
    private final RefreshTokenRepository refreshTokens;
    private final UserRepository users;
    private final SecurityProperties props;
    private final Clock clock;

    TokenService(JwtEncoder jwtEncoder, RefreshTokenRepository refreshTokens, UserRepository users,
                 SecurityProperties props, Clock clock) {
        this.jwtEncoder = jwtEncoder;
        this.refreshTokens = refreshTokens;
        this.users = users;
        this.props = props;
        this.clock = clock;
    }

    /** Starts a new session (new token family). */
    @Transactional
    AuthResult startSession(User user, RefreshToken.Audience audience, ClientInfo client) {
        return issue(user, audience, Uuids.v7(), client, null);
    }

    /**
     * Exchanges a refresh token for a new pair. A token that was already rotated (outside the short grace
     * window) signals theft: the whole family is revoked and the user must sign in again.
     */
    @Transactional(noRollbackFor = ApiException.class)
    AuthResult rotate(String rawRefreshToken, RefreshToken.Audience audience, ClientInfo client) {
        Instant now = clock.instant();
        RefreshToken current = refreshTokens.findByTokenHashForUpdate(Hashing.sha256Hex(rawRefreshToken))
                .filter(t -> t.getAudience() == audience)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_REFRESH_TOKEN));

        if (current.getRevokedAt() != null) {
            boolean rotatedJustNow = current.getReplacedById() != null
                    && current.getRevokedAt().plus(CONCURRENT_REFRESH_GRACE).isAfter(now);
            if (!rotatedJustNow && current.getReplacedById() != null) {
                log.warn("Refresh token reuse detected for user {}; revoking session family {}",
                        current.getUserId(), current.getFamilyId());
                refreshTokens.revokeFamily(current.getFamilyId(), now);
            }
            throw new ApiException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        if (!current.isActive(now)) {
            throw new ApiException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        User user = users.findById(current.getUserId())
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_REFRESH_TOKEN));
        if (user.isDisabled() || user.isLocked(now)
                || (audience == RefreshToken.Audience.ADMIN && !user.isStaff())) {
            refreshTokens.revokeFamily(current.getFamilyId(), now);
            throw new ApiException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        return issue(user, audience, current.getFamilyId(), client, current);
    }

    /** Ends the session the refresh token belongs to. Unknown tokens are ignored. */
    @Transactional
    void revokeSession(String rawRefreshToken) {
        refreshTokens.findByTokenHashForUpdate(Hashing.sha256Hex(rawRefreshToken))
                .ifPresent(t -> refreshTokens.revokeFamily(t.getFamilyId(), clock.instant()));
    }

    @Transactional
    void revokeOtherSessions(UUID userId, UUID keepFamilyId) {
        if (keepFamilyId == null) {
            refreshTokens.revokeAllForUser(userId, clock.instant());
        } else {
            refreshTokens.revokeAllForUserExceptFamily(userId, keepFamilyId, clock.instant());
        }
    }

    private AuthResult issue(User user, RefreshToken.Audience audience, UUID familyId, ClientInfo client,
                             RefreshToken previous) {
        Instant now = clock.instant();
        Duration refreshTtl = audience == RefreshToken.Audience.ADMIN
                ? props.adminRefreshTokenTtl() : props.refreshTokenTtl();

        String rawRefresh = Hashing.randomToken(32);
        RefreshToken next = new RefreshToken(user.getId(), Hashing.sha256Hex(rawRefresh), familyId, audience,
                now.plus(refreshTtl), client.userAgent(), client.ip());
        refreshTokens.save(next);
        if (previous != null) {
            previous.rotateTo(next.getId(), now);
        }

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(props.issuer())
                .subject(user.getId().toString())
                .audience(java.util.List.of(audience == RefreshToken.Audience.ADMIN
                        ? JwtClaims.AUD_ADMIN : JwtClaims.AUD_CUSTOMER))
                .issuedAt(now)
                .expiresAt(now.plus(props.accessTokenTtl()))
                .id(UUID.randomUUID().toString())
                .claim(JwtClaims.ROLES, user.roleCodes())
                .claim("sid", familyId.toString())
                .build();
        String access = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(), claims)).getTokenValue();

        return new AuthResult(UserView.of(user), access, rawRefresh, refreshTtl);
    }
}
