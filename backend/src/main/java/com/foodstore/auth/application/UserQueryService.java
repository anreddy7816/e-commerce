package com.foodstore.auth.application;

import com.foodstore.auth.domain.User;
import com.foodstore.auth.infra.UserRepository;
import com.foodstore.common.audit.AuditService;
import com.foodstore.common.error.ApiException;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** User profile operations that other modules (customer, admin) are allowed to call. */
@Service
public class UserQueryService {

    private final UserRepository users;
    private final AuditService audit;

    public UserQueryService(UserRepository users, AuditService audit) {
        this.users = users;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public UserView get(UUID userId) {
        return users.findById(userId).map(UserView::of).orElseThrow(ApiException::notFound);
    }

    @Transactional
    public UserView updateName(UUID userId, String fullName) {
        User user = users.findById(userId).orElseThrow(ApiException::notFound);
        String before = user.getFullName();
        user.setFullName(fullName.strip());
        audit.record("PROFILE_UPDATED", "USER", userId, Map.of("fullName", before), Map.of("fullName", user.getFullName()));
        return UserView.of(user);
    }
}
