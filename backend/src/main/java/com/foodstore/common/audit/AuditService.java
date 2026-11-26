package com.foodstore.common.audit;

import com.foodstore.common.security.CurrentUser;
import com.foodstore.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Records who changed what. Called inside the business transaction ({@code MANDATORY}) so the audit row
 * commits or rolls back together with the change it describes.
 */
@Service
public class AuditService {

    /** Keys whose values are never written to the audit log. */
    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password", "passwordHash", "token", "tokenHash", "otp", "code", "codeHash", "secret");

    private final AuditLogRepository repository;

    public AuditService(AuditLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String action, String entityType, Object entityId,
                       Map<String, Object> before, Map<String, Object> after) {
        UUID actorId = CurrentUser.idOrNull();
        String actorRole = CurrentUser.primaryRoleOrNull();
        recordAs(actorId, actorRole, action, entityType, entityId, before, after);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordAs(UUID actorId, String actorRole, String action, String entityType, Object entityId,
                         Map<String, Object> before, Map<String, Object> after) {
        repository.save(new AuditLog(actorId, actorRole, action, entityType,
                entityId == null ? null : entityId.toString(),
                redact(before), redact(after), currentIp(), MDC.get(RequestIdFilter.MDC_KEY)));
    }

    static Map<String, Object> redact(Map<String, Object> values) {
        if (values == null) {
            return null;
        }
        Map<String, Object> copy = new HashMap<>(values);
        copy.replaceAll((k, v) -> SENSITIVE_KEYS.contains(k) ? "[REDACTED]" : v);
        return copy;
    }

    private static String currentIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest req = attrs.getRequest();
            return req.getRemoteAddr();
        }
        return null;
    }
}
