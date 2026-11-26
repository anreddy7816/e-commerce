package com.foodstore.auth.application;

import com.foodstore.auth.domain.User;
import java.util.List;
import java.util.UUID;

/** Read model of a user that other modules may depend on (never the entity itself). */
public record UserView(UUID id, String fullName, String email, String phone, boolean emailVerified,
                       boolean phoneVerified, List<String> roles) {

    static UserView of(User u) {
        return new UserView(u.getId(), u.getFullName(), u.getEmail(), u.getPhone(),
                u.getEmailVerifiedAt() != null, u.getPhoneVerifiedAt() != null, u.roleCodes());
    }
}
