package com.foodstore.auth.application;

import com.foodstore.auth.domain.OtpChallenge;
import com.foodstore.auth.domain.RefreshToken;
import com.foodstore.auth.domain.User;
import com.foodstore.auth.infra.OtpChallengeRepository;
import com.foodstore.auth.infra.RoleRepository;
import com.foodstore.auth.infra.UserRepository;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.security.RateLimiter;
import com.foodstore.common.security.RateLimiter.Limit;
import com.foodstore.common.security.RoleCode;
import com.foodstore.common.security.SecurityProperties;
import com.foodstore.common.util.Hashing;
import com.foodstore.common.util.PhoneNumbers;
import com.foodstore.common.web.ClientInfo;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Mobile OTP sign-in: 6-digit code, 5-minute expiry, limited attempts and request rate. Codes are stored as
 * HMAC-SHA256 with a server-side pepper; a new code invalidates the previous one.
 */
@Service
public class OtpService {

    private static final Logger log = LoggerFactory.getLogger(OtpService.class);
    private static final String DEFAULT_NAME = "Customer";

    private final OtpChallengeRepository challenges;
    private final UserRepository users;
    private final RoleRepository roles;
    private final TokenService tokens;
    private final SmsSender smsSender;
    private final RateLimiter rateLimiter;
    private final SecurityProperties props;
    private final Clock clock;
    private final String pepper;

    public OtpService(OtpChallengeRepository challenges, UserRepository users, RoleRepository roles,
                      TokenService tokens, SmsSender smsSender, RateLimiter rateLimiter,
                      SecurityProperties props, Clock clock) {
        this.challenges = challenges;
        this.users = users;
        this.roles = roles;
        this.tokens = tokens;
        this.smsSender = smsSender;
        this.rateLimiter = rateLimiter;
        this.props = props;
        this.clock = clock;
        if (StringUtils.hasText(props.otpPepper())) {
            this.pepper = props.otpPepper();
        } else if (props.requireConfiguredKeys()) {
            throw new IllegalStateException("APP_SECURITY_OTP_PEPPER must be set in this environment");
        } else {
            log.warn("No OTP pepper configured: using a random one (dev/test only)");
            this.pepper = Hashing.randomToken(32);
        }
    }

    /** Sends a sign-in code. The response never reveals whether the phone has an account. */
    @Transactional
    public void requestLoginOtp(String rawPhone, ClientInfo client) {
        String phone = PhoneNumbers.normalize(rawPhone);
        rateLimiter.consume(Limit.OTP_REQUEST_PER_IP, client.ip());
        rateLimiter.consume(Limit.OTP_REQUEST_PER_PHONE, phone);

        Instant now = clock.instant();
        challenges.invalidateOpen(phone, OtpChallenge.Purpose.LOGIN, now);
        String code = Hashing.randomDigits(6);
        challenges.save(new OtpChallenge(phone, OtpChallenge.Purpose.LOGIN, hash(phone, OtpChallenge.Purpose.LOGIN, code),
                now.plus(props.otpTtl()), client.ip()));
        smsSender.sendOtp(phone, code);
    }

    /**
     * Verifies a sign-in code and starts a customer session, creating the account on first sign-in.
     * Wrong attempts are committed (no rollback) so the attempt limit can't be bypassed.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public AuthResult verifyLoginOtp(String rawPhone, String code, String fullName, ClientInfo client) {
        rateLimiter.consume(Limit.OTP_VERIFY_PER_IP, client.ip());
        String phone = PhoneNumbers.normalize(rawPhone);
        Instant now = clock.instant();

        OtpChallenge challenge = challenges
                .findFirstByPhoneAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(phone, OtpChallenge.Purpose.LOGIN)
                .filter(c -> c.isUsable(now, props.otpMaxAttempts()))
                .orElseThrow(OtpService::invalidOtp);
        challenge.registerAttempt();
        String expected = hash(phone, OtpChallenge.Purpose.LOGIN, code == null ? "" : code.strip());
        if (!Hashing.constantTimeEquals(expected, challenge.getCodeHash())) {
            throw invalidOtp();
        }
        challenge.consume(now);

        User user = users.findByPhone(phone).orElseGet(() -> {
            User created = new User(StringUtils.hasText(fullName) ? fullName.strip() : DEFAULT_NAME, null, phone);
            created.addRole(roles.findByCode(RoleCode.CUSTOMER).orElseThrow());
            return users.save(created);
        });
        if (user.isDisabled()) {
            throw new ApiException(ErrorCode.ACCOUNT_DISABLED, "This account has been disabled. Contact support.");
        }
        if (user.getStatus() == com.foodstore.auth.domain.UserStatus.LOCKED) {
            throw new ApiException(ErrorCode.ACCOUNT_LOCKED, "This account is locked. Contact support.");
        }
        // A correct OTP proves possession of the phone, so it also clears a temporary password lockout.
        user.markPhoneVerified(now);
        user.registerSuccessfulLogin(now);
        return tokens.startSession(user, RefreshToken.Audience.CUSTOMER, client);
    }

    private String hash(String phone, OtpChallenge.Purpose purpose, String code) {
        return Hashing.hmacSha256Hex(pepper, phone + '|' + purpose + '|' + code);
    }

    private static ApiException invalidOtp() {
        return new ApiException(ErrorCode.INVALID_OTP, "The code is incorrect or has expired. Request a new one.");
    }
}
