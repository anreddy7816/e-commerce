package com.foodstore.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.foodstore.common.security.RateLimiter;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Base class for integration tests: full Spring context, MockMvc and a real PostgreSQL.
 * <p>
 * Database: if {@code TEST_DB_URL} is set (plus optional {@code TEST_DB_USERNAME}/{@code TEST_DB_PASSWORD}),
 * tests use that database — handy on machines without Docker. Otherwise a PostgreSQL Testcontainer is
 * started (the default in CI).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(IntegrationTest.TestBeans.class)
public abstract class IntegrationTest {

    private static final String EXTERNAL_URL = System.getenv("TEST_DB_URL");
    private static final PostgreSQLContainer<?> POSTGRES;

    static {
        if (EXTERNAL_URL == null || EXTERNAL_URL.isBlank()) {
            POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");
            POSTGRES.start();
        } else {
            POSTGRES = null;
        }
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        if (POSTGRES != null) {
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", POSTGRES::getUsername);
            registry.add("spring.datasource.password", POSTGRES::getPassword);
        } else {
            registry.add("spring.datasource.url", () -> EXTERNAL_URL);
            registry.add("spring.datasource.username", () -> envOr("TEST_DB_USERNAME", "foodstore"));
            registry.add("spring.datasource.password", () -> envOr("TEST_DB_PASSWORD", "foodstore"));
        }
    }

    @TestConfiguration
    static class TestBeans {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }
    }

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected ObjectMapper json;
    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected MutableClock clock;
    @Autowired
    private RateLimiter rateLimiter;

    /** Tables never truncated: Flyway history and the seeded role catalogue. */
    private static final List<String> KEEP = List.of("flyway_schema_history", "roles");

    @BeforeEach
    void cleanState() {
        List<String> tables = jdbc.queryForList(
                "select tablename from pg_tables where schemaname = 'public'", String.class);
        List<String> toTruncate = new ArrayList<>(tables);
        toTruncate.removeAll(KEEP);
        if (!toTruncate.isEmpty()) {
            jdbc.execute("TRUNCATE " + String.join(", ", toTruncate) + " CASCADE");
        }
        rateLimiter.reset();
        clock.reset();
    }

    // ------------------------------------------------------------------ helpers

    private static final String STAFF_PASSWORD = "staff password for tests";

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    /** Creates a staff user with the given roles and returns their admin access cookie. */
    protected Cookie staffSession(String email, com.foodstore.common.security.RoleCode... roles) throws Exception {
        java.util.UUID id = java.util.UUID.randomUUID();
        jdbc.update("insert into users (id, email, password_hash, full_name) values (?, ?, ?, ?)",
                id, email, passwordEncoder.encode(STAFF_PASSWORD), "Staff " + email);
        for (com.foodstore.common.security.RoleCode role : roles) {
            jdbc.update("insert into user_roles (user_id, role_id) select ?, id from roles where code = ?",
                    id, role.name());
        }
        MvcResult login = mvc.perform(postJson("/api/v1/admin/auth/login",
                Map.of("identifier", email, "password", STAFF_PASSWORD))).andReturn();
        if (login.getResponse().getStatus() != 200) {
            throw new IllegalStateException("Staff login failed: " + login.getResponse().getContentAsString());
        }
        return cookie(login, "fs_adm_at");
    }

    protected String toJson(Object body) throws Exception {
        return json.writeValueAsString(body);
    }

    protected JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    /** POST with JSON body and a valid CSRF token. */
    protected MockHttpServletRequestBuilder postJson(String url, Object body) throws Exception {
        return post(url).with(xsrf()).contentType(MediaType.APPLICATION_JSON).content(toJson(body));
    }

    /**
     * Real double-submit CSRF: the same value in the {@code XSRF-TOKEN} cookie and {@code X-XSRF-TOKEN}
     * header, validated by the production {@code CookieCsrfTokenRepository} (no test-only bypass).
     */
    protected static org.springframework.test.web.servlet.request.RequestPostProcessor xsrf() {
        return request -> {
            String token = "test-csrf-token";
            Cookie existing[] = request.getCookies();
            Cookie[] all = existing == null ? new Cookie[1] : java.util.Arrays.copyOf(existing, existing.length + 1);
            all[all.length - 1] = new Cookie("XSRF-TOKEN", token);
            request.setCookies(all);
            request.addHeader("X-XSRF-TOKEN", token);
            return request;
        };
    }

    /** Collects the cookies set by a response so they can be sent with the next request. */
    protected static Cookie[] cookies(MvcResult result) {
        MockHttpServletResponse r = result.getResponse();
        return r.getCookies();
    }

    protected static Cookie cookie(MvcResult result, String name) {
        return result.getResponse().getCookie(name);
    }

    protected static Map<String, Object> registration(String email, String phone) {
        Map<String, Object> m = new java.util.HashMap<>();
        m.put("fullName", "Test Customer");
        m.put("email", email);
        m.put("phone", phone);
        m.put("password", "correct horse battery");
        return m;
    }

    private static String envOr(String key, String fallback) {
        String v = System.getenv(key);
        return v == null || v.isBlank() ? fallback : v;
    }
}
