package com.example.uberprojectentityservice;

import com.example.contracts.App;
import com.example.contracts.RatingChanged;
import com.example.contracts.UserRegistered;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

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
    @Autowired
    private RatingListener ratings;
    @Autowired
    private ProfileService profiles;
    @Autowired
    private DocumentStore store;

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
        assertThat(put(STAFF, "/api/v1/drivers/10/approval", "{\"status\":\"APPROVED\"}")).hasStatus(422); // no documents yet
        uploadAll(10);
        assertThat(put(STAFF, "/api/v1/drivers/10/approval", "{\"status\":\"APPROVED\"}")).hasStatusOk();
        assertThat(put(driver(10), "/api/v1/drivers/me", details("L10", "P10"))).bodyJson().extractingPath("$.approvalStatus").isEqualTo("APPROVED");
        assertThat(put(driver(10), "/api/v1/drivers/me", details("L10", "P11"))).bodyJson().extractingPath("$.approvalStatus").isEqualTo("PENDING");
        assertThat(db.sql("select payload from outbox where event_key = '10' order by id").query(String.class).list()).hasSize(4)
                .allMatch(event -> event.contains("\"carType\":\"SUV\"")).element(1).asString().contains("APPROVED");
    }

    private static final byte[] PDF = "%PDF-1.7 test".getBytes(StandardCharsets.US_ASCII);

    private MvcTestResult upload(long driver, DocumentType type, LocalDate expiresOn, byte[] content) {
        return mvc.perform(multipart(HttpMethod.PUT, "/api/v1/drivers/me/documents/{type}", type)
                .file(new MockMultipartFile("file", "x.html", "text/html", content)).param("expiresOn", expiresOn.toString()).with(driver(driver)));
    }

    private void uploadAll(long driver) {
        for (DocumentType type : DocumentType.values()) {
            assertThat(upload(driver, type, LocalDate.now().plusYears(1), PDF)).hasStatusOk().bodyJson().extractingPath("$.contentType").isEqualTo("application/pdf");
        }
    }

    @Test
    void documentsAreCheckedAndPrivate() {
        register(30, App.DRIVER, "Asha");
        LocalDate nextYear = LocalDate.now().plusYears(1);
        assertThat(upload(30, DocumentType.LICENCE, nextYear, "<script>".getBytes(StandardCharsets.UTF_8))).hasStatus(415);
        assertThat(upload(30, DocumentType.LICENCE, LocalDate.now().minusDays(2), PDF)).hasStatus(422);
        assertThat(upload(30, DocumentType.LICENCE, nextYear, PDF)).hasStatusOk();
        String file = "/api/v1/drivers/30/documents/LICENCE/file";
        MvcTestResult download = mvc.get().uri(file).with(STAFF).exchange();
        assertThat(download).hasStatusOk().hasHeader("Content-Disposition", "attachment; filename=\"licence.pdf\"").hasHeader("X-Content-Type-Options", "nosniff");
        assertThat(download.getResponse().getContentAsByteArray()).isEqualTo(PDF);
        assertThat(mvc.get().uri("/api/v1/drivers/me/documents/LICENCE/file").with(driver(30))).hasStatusOk();
        assertThat(mvc.get().uri("/api/v1/drivers/me/documents/LICENCE/file").with(driver(31))).hasStatus(404);
        assertThat(mvc.get().uri(file).with(driver(30))).hasStatus(403);
        assertThat(mvc.get().uri(file).with(as("901", "ride:view"))).hasStatus(403);
        assertThat(mvc.get().uri("/api/v1/drivers/30/documents").with(STAFF)).bodyJson().extractingPath("$[0].type").isEqualTo("LICENCE");
    }

    @Test
    void aNewOrExpiredDocumentNeedsANewApproval() {
        register(40, App.DRIVER, "Asha");
        put(driver(40), "/api/v1/drivers/me", details("L40", "P40"));
        uploadAll(40);
        String key = "select object_key from driver_document where driver_id = 40 and type = 'INSURANCE'";
        String oldFile = db.sql(key).query(String.class).single();
        assertThat(put(STAFF, "/api/v1/drivers/40/approval", "{\"status\":\"APPROVED\"}")).hasStatusOk();
        assertThat(upload(40, DocumentType.INSURANCE, LocalDate.now().plusYears(1), PDF)).hasStatusOk();
        assertThat(approval(40)).isEqualTo("PENDING");
        assertThatThrownBy(() -> store.get(oldFile)).isInstanceOf(NoSuchKeyException.class);
        assertThat(store.get(db.sql(key).query(String.class).single())).isEqualTo(PDF);

        assertThat(put(STAFF, "/api/v1/drivers/40/approval", "{\"status\":\"APPROVED\"}")).hasStatusOk();
        profiles.stopDriversWithExpiredDocuments();
        assertThat(approval(40)).isEqualTo("APPROVED");
        db.sql("update driver_document set expires_on = '2020-01-01' where driver_id = 40 and type = 'LICENCE'").update();
        profiles.stopDriversWithExpiredDocuments();
        assertThat(approval(40)).isEqualTo("PENDING");
        assertThat(mvc.get().uri("/api/v1/drivers/me").with(driver(40))).bodyJson().extractingPath("$.approvalNote").asString().contains("expired");
        assertThat(put(STAFF, "/api/v1/drivers/40/approval", "{\"status\":\"APPROVED\"}")).hasStatus(422);
        assertThat(db.sql("select payload from outbox where event_key = '40' order by id desc limit 1").query(String.class).single()).contains("PENDING");
    }

    private String approval(long driver) {
        return db.sql("select approval_status from driver where id = ?").param(driver).query(String.class).single();
    }

    @Test
    void ratingsReachTheRightProfile() {
        register(50, App.DRIVER, "D");
        register(50, App.RIDER, "R");
        ratings.onRatingChanged(RatingChanged.of(App.DRIVER, 50L, 4.5, 2));
        assertThat(mvc.get().uri("/api/v1/drivers/50").with(STAFF)).bodyJson().extractingPath("$.rating").isEqualTo(4.5);
        assertThat(mvc.get().uri("/api/v1/riders/50").with(STAFF)).bodyJson().extractingPath("$.rating").isNull();
        ratings.onRatingChanged(RatingChanged.of(App.DRIVER, 50L, 0, 0));
        assertThat(mvc.get().uri("/api/v1/drivers/50").with(STAFF)).bodyJson().extractingPath("$.rating").isNull();
    }

    @Test
    void ridersSaveTheirOwnPlaces() {
        register(60, App.RIDER, "A");
        String path = "/api/v1/riders/me/places";
        String place = "{\"address\":\"MG Road\",\"location\":{\"latitude\":28.6,\"longitude\":77.2}}";
        assertThat(put(rider(60), path + "/Home", place)).hasStatusOk();
        assertThat(put(rider(60), path + "/Home", place.replace("MG Road", "Ring Road"))).hasStatusOk();
        assertThat(mvc.get().uri(path).with(rider(60))).bodyJson().isLenientlyEqualTo("[{\"label\":\"Home\",\"address\":\"Ring Road\"}]");
        assertThat(mvc.get().uri(path).with(rider(61))).bodyText().isEqualTo("[]");
        assertThat(put(rider(60), path + "/Work", place.replace("28.6", "128.6"))).hasStatus(400);
        for (int i = 1; i < 20; i++) {
            assertThat(put(rider(60), path + "/P" + i, place)).hasStatusOk();
        }
        assertThat(put(rider(60), path + "/OneMore", place)).hasStatus(409);
        assertThat(mvc.delete().uri(path + "/Home").with(rider(61))).hasStatus(204);
        assertThat(mvc.delete().uri(path + "/Home").with(rider(60))).hasStatus(204);
        assertThat(mvc.get().uri(path).with(rider(60))).bodyJson().extractingPath("$.length()").isEqualTo(19);
        assertThat(mvc.get().uri(path).with(driver(60))).hasStatus(403);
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
