package com.example.uberprojectentityservice;

import com.example.contracts.App;
import com.example.contracts.UserRegistered;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestDatabase.class)
class ProfileApiTest {

    private static final RequestPostProcessor STAFF = as("900", "driver:view", "driver:approve", "rider:view");

    @Autowired
    private MockMvcTester mvc;
    @Autowired
    private UserRegisteredListener listener;
    @Autowired
    private JdbcClient db;

    private static RequestPostProcessor as(String subject, String... authorities) {
        return jwt().jwt(token -> token.subject(subject)).authorities(AuthorityUtils.createAuthorityList(authorities));
    }

    private static RequestPostProcessor rider(long id) {
        return as(String.valueOf(id), "ROLE_RIDER");
    }

    private static RequestPostProcessor driver(long id) {
        return as(String.valueOf(id), "ROLE_DRIVER");
    }

    private void register(long id, App app, String name) {
        listener.onUserRegistered(UserRegistered.of(id, app, name, "+919800000000"));
    }

    private MvcTestResult put(RequestPostProcessor who, String path, String body) {
        return mvc.put().uri(path).with(who).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private static String details(String licence, String plate) {
        return """
                {"name":"Asha","licenseNumber":"%s","aadhaarNumber":"secret-id",
                 "car":{"plateNumber":"%s","brand":"Tata","model":"Nexon","carType":"SUV","color":"Blue"}}
                """.formatted(licence, plate);
    }

    @Test
    void aSignupCreatesTheProfileOnceEvenIfTheEventRepeats() {
        register(1, App.RIDER, "A");
        assertThat(put(rider(1), "/api/v1/riders/me", "{\"name\":\"B\"}")).hasStatusOk();
        register(1, App.RIDER, "A");
        assertThat(mvc.get().uri("/api/v1/riders/me").with(rider(1))).hasStatusOk().bodyJson().extractingPath("$.name").isEqualTo("B");
        assertThat(mvc.get().uri("/api/v1/drivers/1").with(STAFF)).hasStatus(404);
    }

    @Test
    void onlyStaffAndServicesReadOtherProfiles() {
        register(2, App.RIDER, "A");
        assertThat(mvc.get().uri("/api/v1/riders/2").with(rider(3))).hasStatus(403);
        assertThat(mvc.get().uri("/api/v1/riders/2").with(driver(3))).hasStatus(403);
        assertThat(mvc.get().uri("/api/v1/riders/2").with(STAFF)).hasStatusOk();
        assertThat(mvc.get().uri("/api/v1/riders/2").with(as("service:x", "ROLE_SERVICE"))).hasStatusOk();
        assertThat(mvc.get().uri("/api/v1/riders/2")).hasStatus(401).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(mvc.get().uri("/api/v1/drivers/me").with(rider(2))).hasStatus(403);
    }

    @Test
    void driversWaitForApprovalAndTheAadhaarNumberIsNeverReturned() {
        register(10, App.DRIVER, "Asha");
        assertThat(put(STAFF, "/api/v1/drivers/10/approval", "{\"status\":\"APPROVED\"}")).hasStatus(422);
        MvcTestResult result = put(driver(10), "/api/v1/drivers/me", details("L10", "P10"));
        assertThat(result).hasStatusOk().bodyJson().extractingPath("$.approvalStatus").isEqualTo("PENDING");
        assertThat(result).bodyJson().extractingPath("$.car.plateNumber").isEqualTo("P10");
        assertThat(result).bodyText().doesNotContain("secret-id");

        assertThat(put(driver(10), "/api/v1/drivers/10/approval", "{\"status\":\"APPROVED\"}")).hasStatus(403);
        assertThat(put(STAFF, "/api/v1/drivers/10/approval", "{\"status\":\"APPROVED\"}")).hasStatusOk();
        assertThat(put(driver(10), "/api/v1/drivers/me", details("L10", "P10"))).bodyJson().extractingPath("$.approvalStatus").isEqualTo("APPROVED");
        assertThat(put(driver(10), "/api/v1/drivers/me", details("L10", "P11"))).bodyJson().extractingPath("$.approvalStatus").isEqualTo("PENDING");
        assertThat(db.sql("select payload from outbox where event_key = '10' order by id").query(String.class).list()).hasSize(4)
                .allMatch(event -> event.contains("\"carType\":\"SUV\"")).element(1).asString().contains("APPROVED");
    }

    @Test
    void aLicenceBelongsToOneDriver() {
        register(20, App.DRIVER, "A");
        register(21, App.DRIVER, "B");
        assertThat(put(driver(20), "/api/v1/drivers/me", details("L20", "P20"))).hasStatusOk();
        assertThat(put(driver(21), "/api/v1/drivers/me", details("L20", "P21"))).hasStatus(409);
    }

    @Test
    void errorsUseProblemDetail() {
        assertThat(mvc.get().uri("/api/v1/riders/999").with(STAFF)).hasStatus(404).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(put(rider(1), "/api/v1/riders/me", "{\"name\":\"\"}")).hasStatus(400).bodyJson().extractingPath("$.errors.name").isNotNull();
    }
}
