package com.foodstore.auth;

import com.foodstore.auth.application.AdminBootstrapRunner;
import com.foodstore.support.IntegrationTest;
import java.lang.reflect.Method;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminAuthIT extends IntegrationTest {

    private static final String ADMIN_EMAIL = "owner@example.com";
    private static final String ADMIN_PASSWORD = "a long admin passphrase";

    @Autowired
    private AdminBootstrapRunner bootstrap;

    @BeforeEach
    void createAdmin() throws Exception {
        assertThat(bootstrapAdmin(ADMIN_EMAIL, ADMIN_PASSWORD)).isZero();
    }

    private int bootstrapAdmin(String email, String password) throws Exception {
        Method m = AdminBootstrapRunner.class.getDeclaredMethod("createAdmin", String.class, String.class, String.class);
        m.setAccessible(true);
        return (int) m.invoke(bootstrap, email, password, "Owner");
    }

    private MvcResult adminLogin(String email, String password) throws Exception {
        return mvc.perform(postJson("/api/v1/admin/auth/login", Map.of("identifier", email, "password", password)))
                .andReturn();
    }

    @Test
    void bootstrapIsAuditedAndRefusedWhenAnAdminExists() throws Exception {
        assertThat(bootstrapAdmin("second@example.com", "another long passphrase")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'ADMIN_BOOTSTRAPPED'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void adminSignsInWithAdminCookiesAndSeesPermissions() throws Exception {
        MvcResult login = adminLogin(ADMIN_EMAIL, ADMIN_PASSWORD);
        assertThat(login.getResponse().getStatus()).isEqualTo(200);
        assertThat(cookie(login, "fs_adm_at")).isNotNull();
        assertThat(cookie(login, "fs_adm_rt").getPath()).isEqualTo("/api/v1/admin/auth");
        assertThat(cookie(login, "fs_at")).isNull();

        mvc.perform(get("/api/v1/admin/me").cookie(cookie(login, "fs_adm_at")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("ADMIN"))
                .andExpect(jsonPath("$.permissions").isArray());

        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'ADMIN_LOGIN'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void customerCannotSignInToAdminPortal() throws Exception {
        mvc.perform(postJson("/api/v1/auth/register", registration("cust@example.com", null)))
                .andExpect(status().isCreated());
        MvcResult r = adminLogin("cust@example.com", "correct horse battery");
        assertThat(r.getResponse().getStatus()).isEqualTo(401);
        assertThat(body(r).get("code").asText()).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void customerTokenIsRejectedOnAdminEndpointsEvenIfRenamedToAdminCookie() throws Exception {
        MvcResult reg = mvc.perform(postJson("/api/v1/auth/register", registration("sneaky@example.com", null)))
                .andReturn();
        String customerToken = cookie(reg, "fs_at").getValue();

        mvc.perform(get("/api/v1/admin/me").cookie(cookie(reg, "fs_at")))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/me").cookie(new jakarta.servlet.http.Cookie("fs_adm_at", customerToken)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminTokenIsRejectedOnCustomerEndpoints() throws Exception {
        MvcResult login = adminLogin(ADMIN_EMAIL, ADMIN_PASSWORD);
        String adminToken = cookie(login, "fs_adm_at").getValue();
        mvc.perform(get("/api/v1/me").cookie(new jakarta.servlet.http.Cookie("fs_at", adminToken)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminRefreshAndLogout() throws Exception {
        MvcResult login = adminLogin(ADMIN_EMAIL, ADMIN_PASSWORD);
        MvcResult refreshed = mvc.perform(post("/api/v1/admin/auth/refresh").with(xsrf())
                        .cookie(cookie(login, "fs_adm_rt")))
                .andExpect(status().isOk()).andReturn();
        // a customer refresh endpoint must not accept the admin refresh token
        mvc.perform(post("/api/v1/auth/refresh").with(xsrf())
                        .cookie(new jakarta.servlet.http.Cookie("fs_rt", cookie(refreshed, "fs_adm_rt").getValue())))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/admin/auth/logout").with(xsrf()).cookie(cookie(refreshed, "fs_adm_rt")))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/admin/auth/refresh").with(xsrf()).cookie(cookie(refreshed, "fs_adm_rt")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void failedAdminLoginsAreAudited() throws Exception {
        adminLogin(ADMIN_EMAIL, "wrong password here");
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'ADMIN_LOGIN_FAILED'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void unknownPathsOutsideApiAreDenied() throws Exception {
        mvc.perform(get("/internal/secret")).andExpect(status().isUnauthorized());
    }
}
