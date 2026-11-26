package com.foodstore.auth.api;

import com.foodstore.auth.application.UserView;
import com.foodstore.common.security.Permission;
import com.foodstore.common.security.RoleCode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** Request/response bodies of the auth endpoints. */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Email @Size(max = 254) String email,
            @Size(max = 20) @Schema(description = "Optional Indian mobile number", example = "9876543210") String phone,
            @NotBlank @Size(min = 8, max = 128) String password) {
    }

    public record LoginRequest(
            @NotBlank @Size(max = 254) @Schema(description = "Email or mobile number") String identifier,
            @NotBlank @Size(max = 128) String password) {
    }

    public record OtpRequest(
            @NotBlank @Size(max = 20) @Schema(example = "9876543210") String phone) {
    }

    public record OtpVerifyRequest(
            @NotBlank @Size(max = 20) String phone,
            @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "must be 6 digits") String code,
            @Size(max = 120) @Schema(description = "Used only when the account is created on first sign-in")
            String fullName) {
    }

    public record ChangePasswordRequest(
            @Size(max = 128) @Schema(description = "Required when the account already has a password")
            String currentPassword,
            @NotBlank @Size(min = 8, max = 128) String newPassword) {
    }

    public record CsrfResponse(String headerName, String token) {
    }

    /** The signed-in customer. */
    public record AuthUserResponse(UUID id, String fullName, String email, String phone, boolean emailVerified,
                                   boolean phoneVerified) {

        static AuthUserResponse of(UserView u) {
            return new AuthUserResponse(u.id(), u.fullName(), u.email(), u.phone(), u.emailVerified(),
                    u.phoneVerified());
        }
    }

    /** The signed-in staff member with effective permissions (for showing/hiding admin UI). */
    public record AdminUserResponse(UUID id, String fullName, String email, List<String> roles,
                                    Set<String> permissions) {

        static AdminUserResponse of(UserView u) {
            Set<String> perms = new TreeSet<>();
            for (String r : u.roles()) {
                RoleCode.valueOf(r).permissions().stream().map(Permission::name).forEach(perms::add);
            }
            return new AdminUserResponse(u.id(), u.fullName(), u.email(), u.roles(), perms);
        }
    }
}
