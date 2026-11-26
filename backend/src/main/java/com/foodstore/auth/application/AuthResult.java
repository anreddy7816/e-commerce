package com.foodstore.auth.application;

import java.time.Duration;

/** Outcome of a successful sign-in or refresh: who the user is plus the raw tokens to put in cookies. */
public record AuthResult(UserView user, String accessToken, String refreshToken, Duration refreshTtl) {
}
