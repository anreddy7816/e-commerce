package com.foodstore.auth.application;

import com.foodstore.auth.domain.RefreshToken;
import com.foodstore.auth.domain.User;
import com.foodstore.auth.infra.RoleRepository;
import com.foodstore.auth.infra.UserRepository;
import com.foodstore.common.audit.AuditService;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.security.RateLimiter;
import com.foodstore.common.security.RateLimiter.Limit;
import com.foodstore.common.security.RoleCode;
import com.foodstore.common.security.SecurityProperties;
import com.foodstore.common.util.Masking;
import com.foodstore.common.util.PhoneNumbers;
import com.foodstore.common.web.ClientInfo;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Registration, password sign-in, refresh, sign-out and password change for customers and staff. */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository users;
    private final RoleRepository roles;
    private final TokenService tokens;
    private final PasswordEncoder passwordEncoder;
    private final RateLimiter rateLimiter;
    private final AuditService audit;
    private final SecurityProperties props;
    private final Clock clock;
    /** Compared against when the user doesn't exist, so response time doesn't reveal valid accounts. */
    private final String dummyHash;

    public AuthService(UserRepository users, RoleRepository roles, TokenService tokens,
                       PasswordEncoder passwordEncoder, RateLimiter rateLimiter, AuditService audit,
                       SecurityProperties props, Clock clock) {
        this.users = users;
        this.roles = roles;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
        this.props = props;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode("dummy-password-for-timing");
    }

    public record RegisterCommand(String fullName, String email, String phone, String password) {
    }

    @Transactional
    public AuthResult register(RegisterCommand cmd, ClientInfo client) {
        rateLimiter.consume(Limit.REGISTER_PER_IP, client.ip());
        String email = normalizeEmail(cmd.email());
        String phone = cmd.phone() == null || cmd.phone().isBlank() ? null : PhoneNumbers.normalize(cmd.phone());
        PasswordPolicy.check(cmd.password(), email, phone == null ? null : phone.substring(3));

        if (users.existsByEmail(email)) {
            throw new ApiException(ErrorCode.EMAIL_ALREADY_REGISTERED,
                    "An account with this email already exists. Try signing in.");
        }
        if (phone != null && users.existsByPhone(phone)) {
            throw new ApiException(ErrorCode.PHONE_ALREADY_REGISTERED,
                    "An account with this phone number already exists. Try signing in with OTP.");
        }
        User user = new User(cmd.fullName().strip(), email, phone);
        user.setPasswordHash(passwordEncoder.encode(cmd.password()));
        user.addRole(roles.findByCode(RoleCode.CUSTOMER).orElseThrow());
        user.registerSuccessfulLogin(clock.instant());
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException race) {
            throw new ApiException(ErrorCode.EMAIL_ALREADY_REGISTERED, "An account with these details already exists");
        }
        log.info("Registered user {} ({})", user.getId(), Masking.email(email));
        return tokens.startSession(user, RefreshToken.Audience.CUSTOMER, client);
    }

    /**
     * Password sign-in by email or phone. Failed attempts are committed even though an error is returned,
     * so the lockout counter works.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public AuthResult login(String identifier, String password, RefreshToken.Audience audience, ClientInfo client) {
        rateLimiter.consume(Limit.LOGIN_PER_IP, client.ip());
        String id = identifier == null ? "" : identifier.strip();
        rateLimiter.consume(Limit.LOGIN_PER_IDENTIFIER, id.toLowerCase(Locale.ROOT));

        Instant now = clock.instant();
        Optional<User> found = findByIdentifier(id).flatMap(u -> users.findByIdForUpdate(u.getId()));
        if (found.isEmpty() || found.get().getPasswordHash() == null) {
            passwordEncoder.matches(password, dummyHash);
            throw invalidCredentials();
        }
        User user = found.get();
        if (user.isLocked(now)) {
            throw new ApiException(ErrorCode.ACCOUNT_LOCKED,
                    "Too many failed attempts. Try again later or sign in with OTP.");
        }
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            user.registerFailedLogin(now, props.loginMaxFailures(), props.lockoutDuration());
            if (audience == RefreshToken.Audience.ADMIN && user.isStaff()) {
                audit.recordAs(user.getId(), null, "ADMIN_LOGIN_FAILED", "USER", user.getId(), null, null);
            }
            throw invalidCredentials();
        }
        if (user.isDisabled()) {
            throw new ApiException(ErrorCode.ACCOUNT_DISABLED, "This account has been disabled. Contact support.");
        }
        if (audience == RefreshToken.Audience.ADMIN && !user.isStaff()) {
            throw invalidCredentials();
        }
        if (passwordEncoder.upgradeEncoding(user.getPasswordHash())) {
            user.setPasswordHash(passwordEncoder.encode(password));
        }
        user.registerSuccessfulLogin(now);
        if (audience == RefreshToken.Audience.ADMIN) {
            audit.recordAs(user.getId(), user.roleCodes().get(0), "ADMIN_LOGIN", "USER", user.getId(), null, null);
        }
        return tokens.startSession(user, audience, client);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public AuthResult refresh(String rawRefreshToken, RefreshToken.Audience audience, ClientInfo client) {
        rateLimiter.consume(Limit.REFRESH_PER_IP, client.ip());
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        return tokens.rotate(rawRefreshToken, audience, client);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            tokens.revokeSession(rawRefreshToken);
        }
    }

    /** Changes the password and signs out every other session of this user. */
    @Transactional
    public void changePassword(UUID userId, UUID currentSessionId, String currentPassword, String newPassword) {
        User user = users.findByIdForUpdate(userId).orElseThrow(ApiException::notFound);
        if (user.getPasswordHash() != null && !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS, "Current password is incorrect");
        }
        PasswordPolicy.check(newPassword, user.getEmail(), user.getPhone() == null ? null : user.getPhone().substring(3));
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        tokens.revokeOtherSessions(userId, currentSessionId);
        audit.record("PASSWORD_CHANGED", "USER", userId, null, Map.of("otherSessionsRevoked", true));
    }

    private Optional<User> findByIdentifier(String identifier) {
        if (identifier.contains("@")) {
            return users.findByEmail(normalizeEmail(identifier));
        }
        if (PhoneNumbers.isValid(identifier)) {
            return users.findByPhone(PhoneNumbers.normalize(identifier));
        }
        return Optional.empty();
    }

    static String normalizeEmail(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    private static ApiException invalidCredentials() {
        return new ApiException(ErrorCode.INVALID_CREDENTIALS, "Incorrect email/phone or password");
    }
}
