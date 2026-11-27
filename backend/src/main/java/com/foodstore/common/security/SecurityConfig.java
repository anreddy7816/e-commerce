package com.foodstore.common.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * Two stateless filter chains:
 * <ul>
 *   <li>{@code /api/v1/admin/**}: admin-audience tokens only, from the admin cookie.</li>
 *   <li>everything else under {@code /api/**}: customer-audience tokens, from the customer cookie.</li>
 * </ul>
 * A customer token can therefore never authenticate an admin request, and vice versa.
 * CSRF uses the double-submit cookie pattern ({@code XSRF-TOKEN} cookie + {@code X-XSRF-TOKEN} header).
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    /** Endpoints anyone may call. The access cookie is ignored on these (see {@link CookieBearerTokenResolver}). */
    static final RequestMatcher CUSTOMER_PUBLIC = new OrRequestMatcher(
            path(HttpMethod.GET, "/api/v1/auth/csrf"),
            path(HttpMethod.POST, "/api/v1/auth/register"),
            path(HttpMethod.POST, "/api/v1/auth/login"),
            path(HttpMethod.POST, "/api/v1/auth/refresh"),
            path(HttpMethod.POST, "/api/v1/auth/logout"),
            path(HttpMethod.POST, "/api/v1/auth/otp/request"),
            path(HttpMethod.POST, "/api/v1/auth/otp/verify"),
            path(HttpMethod.GET, "/api/v1/categories"),
            path(HttpMethod.GET, "/api/v1/products"),
            path(HttpMethod.GET, "/api/v1/products/**"),
            path(HttpMethod.GET, "/api/v1/shipping/pincodes/**"),
            path(null, "/api/v1/webhooks/**"));

    /**
     * Endpoints for guests and signed-in customers alike (cart, checkout). Unlike {@link #CUSTOMER_PUBLIC} the
     * access cookie IS read here: a valid one identifies the customer, an expired one gets 401 so the client
     * refreshes and retries (instead of silently switching to a guest cart).
     */
    static final RequestMatcher CUSTOMER_OPTIONAL = new OrRequestMatcher(
            path(null, "/api/v1/cart"),
            path(null, "/api/v1/cart/**"),
            path(HttpMethod.POST, "/api/v1/checkout/quote"),
            // guest checkout: placing, viewing (X-Guest-Token), cancelling and paying for an order.
            // GET /api/v1/orders (order history) is not listed: it needs a signed-in customer.
            path(HttpMethod.POST, "/api/v1/orders"),
            path(null, "/api/v1/orders/*"),
            path(null, "/api/v1/orders/*/cancel"),
            path(HttpMethod.POST, "/api/v1/payments/razorpay/order"),
            path(HttpMethod.POST, "/api/v1/payments/razorpay/verify"),
            // dev/test-only mock Checkout; the controller doesn't exist in prod (404)
            path(HttpMethod.POST, "/api/v1/dev/mock-checkout/*"));

    static final RequestMatcher ADMIN_PUBLIC = new OrRequestMatcher(
            path(HttpMethod.POST, "/api/v1/admin/auth/login"),
            path(HttpMethod.POST, "/api/v1/admin/auth/refresh"),
            path(HttpMethod.POST, "/api/v1/admin/auth/logout"));

    private static RequestMatcher path(HttpMethod method, String pattern) {
        return PathPatternRequestMatcher.withDefaults().matcher(method, pattern);
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        // bcrypt by default; the delegating encoder lets us move to argon2 later without a migration
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    CookieCsrfTokenRepository csrfTokenRepository(SecurityProperties props) {
        CookieCsrfTokenRepository repo = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repo.setCookiePath("/");
        repo.setCookieCustomizer(c -> c.secure(props.cookieSecure()).sameSite("Lax"));
        return repo;
    }

    @Bean
    @Order(1)
    SecurityFilterChain adminChain(HttpSecurity http, @Qualifier("adminJwtDecoder") JwtDecoder adminJwtDecoder,
                                   CookieCsrfTokenRepository csrfRepo, ProblemSecurityHandlers handlers)
            throws Exception {
        http.securityMatcher("/api/v1/admin/**");
        common(http, csrfRepo, handlers);
        http.authorizeHttpRequests(auth -> auth
                        .requestMatchers(ADMIN_PUBLIC).permitAll()
                        .anyRequest().hasRole("STAFF"))
                .oauth2ResourceServer(rs -> rs
                        .bearerTokenResolver(new CookieBearerTokenResolver(
                                AuthCookies.Audience.ADMIN.accessCookie, ADMIN_PUBLIC))
                        .authenticationEntryPoint(handlers)
                        .accessDeniedHandler(handlers)
                        .jwt(jwt -> jwt.decoder(adminJwtDecoder).jwtAuthenticationConverter(authConverter())));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain apiChain(HttpSecurity http, @Qualifier("customerJwtDecoder") JwtDecoder customerJwtDecoder,
                                 CookieCsrfTokenRepository csrfRepo, ProblemSecurityHandlers handlers)
            throws Exception {
        http.securityMatcher("/api/**");
        common(http, csrfRepo, handlers);
        http.authorizeHttpRequests(auth -> auth
                        .requestMatchers(CUSTOMER_PUBLIC).permitAll()
                        .requestMatchers(CUSTOMER_OPTIONAL).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(rs -> rs
                        .bearerTokenResolver(new CookieBearerTokenResolver(
                                AuthCookies.Audience.CUSTOMER.accessCookie, CUSTOMER_PUBLIC))
                        .authenticationEntryPoint(handlers)
                        .accessDeniedHandler(handlers)
                        .jwt(jwt -> jwt.decoder(customerJwtDecoder).jwtAuthenticationConverter(authConverter())));
        return http.build();
    }

    /** Actuator health, API docs (dev only, see application.yml) — everything else is denied. */
    @Bean
    @Order(3)
    SecurityFilterChain fallbackChain(HttpSecurity http, ProblemSecurityHandlers handlers) throws Exception {
        http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(e -> e.authenticationEntryPoint(handlers).accessDeniedHandler(handlers))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers(HttpMethod.GET, "/media/**").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .anyRequest().denyAll());
        return http.build();
    }

    private void common(HttpSecurity http, CookieCsrfTokenRepository csrfRepo, ProblemSecurityHandlers handlers)
            throws Exception {
        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
        http.csrf(csrf -> csrf
                        .csrfTokenRepository(csrfRepo)
                        .csrfTokenRequestHandler(csrfHandler)
                        // webhooks authenticate by provider signature, not by cookie
                        .ignoringRequestMatchers(path(null, "/api/v1/webhooks/**")))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .logout(l -> l.disable())
                .requestCache(rc -> rc.disable())
                .exceptionHandling(e -> e.authenticationEntryPoint(handlers).accessDeniedHandler(handlers))
                .headers(h -> h
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)));
    }

    /** Maps the {@code roles} claim to {@code ROLE_*} authorities plus each role's {@code PERM_*} permissions. */
    static JwtAuthenticationConverter authConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(SecurityConfig::authorities);
        return converter;
    }

    static Collection<GrantedAuthority> authorities(Jwt jwt) {
        List<GrantedAuthority> result = new ArrayList<>();
        List<String> roles = jwt.getClaimAsStringList(JwtClaims.ROLES);
        if (roles == null) {
            return result;
        }
        boolean staff = false;
        for (String r : roles) {
            RoleCode role;
            try {
                role = RoleCode.valueOf(r);
            } catch (IllegalArgumentException unknown) {
                continue;
            }
            result.add(new SimpleGrantedAuthority("ROLE_" + role.name()));
            role.permissions().forEach(p -> result.add(new SimpleGrantedAuthority(p.authority())));
            staff |= role.isStaff();
        }
        if (staff && jwt.getAudience() != null && jwt.getAudience().contains(JwtClaims.AUD_ADMIN)) {
            result.add(new SimpleGrantedAuthority("ROLE_STAFF"));
        }
        return result;
    }
}
