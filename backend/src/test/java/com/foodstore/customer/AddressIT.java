package com.foodstore.customer;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.support.IntegrationTest;
import jakarta.servlet.http.Cookie;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AddressIT extends IntegrationTest {

    private Cookie alice;
    private Cookie bob;

    @BeforeEach
    void users() throws Exception {
        alice = signUp("alice@example.com");
        bob = signUp("bob@example.com");
    }

    private Cookie signUp(String email) throws Exception {
        MvcResult r = mvc.perform(postJson("/api/v1/auth/register", registration(email, null)))
                .andExpect(status().isCreated()).andReturn();
        return cookie(r, "fs_at");
    }

    private static Map<String, Object> address(String label, boolean makeDefault) {
        Map<String, Object> m = new HashMap<>();
        m.put("label", label);
        m.put("fullName", "Alice Rao");
        m.put("phone", "9876543210");
        m.put("line1", "Flat 101, Lotus Residency");
        m.put("line2", "Road No. 12");
        m.put("landmark", "Near park");
        m.put("city", "Hyderabad");
        m.put("stateCode", "ts");
        m.put("pincode", "500034");
        m.put("makeDefault", makeDefault);
        return m;
    }

    private JsonNode create(Cookie who, Map<String, Object> body) throws Exception {
        return body(mvc.perform(postJson("/api/v1/addresses", body).cookie(who))
                .andExpect(status().isCreated()).andReturn());
    }

    @Test
    void firstAddressBecomesDefaultAndIsNormalised() throws Exception {
        JsonNode a = create(alice, address("Home", false));
        assertThat(a.get("isDefault").asBoolean()).isTrue();
        assertThat(a.get("stateCode").asText()).isEqualTo("TS");
        assertThat(a.get("stateName").asText()).isEqualTo("Telangana");
        assertThat(a.get("phone").asText()).isEqualTo("+919876543210");
    }

    @Test
    void makingAnotherAddressDefaultMovesTheFlag() throws Exception {
        JsonNode home = create(alice, address("Home", false));
        JsonNode office = create(alice, address("Office", true));
        assertThat(office.get("isDefault").asBoolean()).isTrue();

        mvc.perform(get("/api/v1/addresses").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].label").value("Office"))
                .andExpect(jsonPath("$[1].isDefault").value(false));

        mvc.perform(post("/api/v1/addresses/" + home.get("id").asText() + "/default").with(xsrf()).cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isDefault").value(true));
        assertThat(jdbc.queryForObject("select count(*) from addresses where is_default", Integer.class)).isEqualTo(1);
    }

    @Test
    void updateChangesFields() throws Exception {
        JsonNode home = create(alice, address("Home", false));
        Map<String, Object> changed = address("Home", false);
        changed.put("city", "Secunderabad");
        changed.put("pincode", "500003");
        mvc.perform(put("/api/v1/addresses/" + home.get("id").asText()).with(xsrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(changed)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.city").value("Secunderabad"))
                .andExpect(jsonPath("$.isDefault").value(true));
    }

    @Test
    void deletingDefaultArchivesItAndPromotesAnother() throws Exception {
        JsonNode home = create(alice, address("Home", false));
        create(alice, address("Office", false));
        mvc.perform(delete("/api/v1/addresses/" + home.get("id").asText()).with(xsrf()).cookie(alice))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/addresses").cookie(alice))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].label").value("Office"))
                .andExpect(jsonPath("$[0].isDefault").value(true));
        // archived, not deleted
        assertThat(jdbc.queryForObject("select count(*) from addresses where archived_at is not null",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void otherCustomersAddressesAreInvisible() throws Exception {
        JsonNode aliceHome = create(alice, address("Home", false));
        String url = "/api/v1/addresses/" + aliceHome.get("id").asText();

        mvc.perform(get(url).cookie(bob)).andExpect(status().isNotFound());
        mvc.perform(put(url).with(xsrf()).cookie(bob).contentType(MediaType.APPLICATION_JSON)
                .content(toJson(address("Hacked", false)))).andExpect(status().isNotFound());
        mvc.perform(delete(url).with(xsrf()).cookie(bob)).andExpect(status().isNotFound());
        mvc.perform(post(url + "/default").with(xsrf()).cookie(bob)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/addresses").cookie(bob)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void invalidPincodeStateAndPhoneAreRejected() throws Exception {
        Map<String, Object> badPin = address("Home", false);
        badPin.put("pincode", "012345");
        mvc.perform(postJson("/api/v1/addresses", badPin).cookie(alice))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("pincode"));

        Map<String, Object> badState = address("Home", false);
        badState.put("stateCode", "XX");
        mvc.perform(postJson("/api/v1/addresses", badState).cookie(alice))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        Map<String, Object> badPhone = address("Home", false);
        badPhone.put("phone", "12345");
        mvc.perform(postJson("/api/v1/addresses", badPhone).cookie(alice))
                .andExpect(status().isBadRequest());
    }

    @Test
    void addressLimitIsEnforced() throws Exception {
        for (int i = 0; i < 20; i++) {
            create(alice, address("A" + i, false));
        }
        mvc.perform(postJson("/api/v1/addresses", address("One too many", false)).cookie(alice))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"));
    }

    @Test
    void profileNameCanBeUpdatedAndIsAudited() throws Exception {
        mvc.perform(patch("/api/v1/me").with(xsrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("fullName", "Alice R."))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Alice R."));
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'PROFILE_UPDATED'",
                Integer.class)).isEqualTo(1);
    }
}
