package com.foodstore.customer.api;

import com.foodstore.auth.application.UserQueryService;
import com.foodstore.auth.application.UserView;
import com.foodstore.common.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "Profile", description = "The signed-in customer's profile")
public class MeController {

    private final UserQueryService users;

    public MeController(UserQueryService users) {
        this.users = users;
    }

    public record MeResponse(UUID id, String fullName, String email, String phone, boolean emailVerified,
                             boolean phoneVerified) {

        static MeResponse of(UserView u) {
            return new MeResponse(u.id(), u.fullName(), u.email(), u.phone(), u.emailVerified(), u.phoneVerified());
        }
    }

    public record UpdateMeRequest(@NotBlank @Size(max = 120) String fullName) {
    }

    @GetMapping
    @Operation(summary = "Current customer profile")
    public MeResponse me() {
        return MeResponse.of(users.get(CurrentUser.id()));
    }

    @PatchMapping
    @Operation(summary = "Update profile (name). Email/phone changes need verification and come later.")
    public MeResponse update(@Valid @RequestBody UpdateMeRequest body) {
        return MeResponse.of(users.updateName(CurrentUser.id(), body.fullName()));
    }
}
