package com.example.uberprojectentityservice;

import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import com.jayway.jsonpath.JsonPath;
import com.example.contracts.AccountStatusChanged;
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
import java.util.List;
import java.util.stream.Stream;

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
    private ProfileUpdatesListener updates;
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
        assertThat(db.sql("select payload from outbox where topic = 'driver.profile' and event_key = '10' order by id").query(String.class).list()).hasSize(4)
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
        assertThat(db.sql("select payload from outbox where topic = 'driver.profile' and event_key = '40' order by id desc limit 1").query(String.class).single()).contains("PENDING");
    }

    private String approval(long driver) {
        return db.sql("select approval_status from driver where id = ?").param(driver).query(String.class).single();
    }

    @Test
    void ratingsReachTheRightProfile() {
        register(50, App.DRIVER, "D");
        register(50, App.RIDER, "R");
        updates.onRatingChanged(RatingChanged.of(App.DRIVER, 50L, 4.5, 2));
        assertThat(mvc.get().uri("/api/v1/drivers/50").with(STAFF)).bodyJson().extractingPath("$.rating").isEqualTo(4.5);
        assertThat(mvc.get().uri("/api/v1/riders/50").with(STAFF)).bodyJson().extractingPath("$.rating").isNull();
        updates.onRatingChanged(RatingChanged.of(App.DRIVER, 50L, 0, 0));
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

    private List<String> audited(String target) {
        return db.sql("select payload from outbox where topic = 'admin.action' and event_key = ? order by id").param(target).query(String.class).list();
    }

    @Test
    void staffSeeMaskedNumbersAndEveryLookIsLogged() {
        register(70, App.DRIVER, "Meera");
        put(driver(70), "/api/v1/drivers/me", details("LICENCE70", "KA70"));
        upload(70, DocumentType.LICENCE, LocalDate.now().plusYears(1), PDF);
        assertThat(mvc.get().uri("/api/v1/drivers/70").with(STAFF)).bodyJson().isLenientlyEqualTo("{\"phoneNumber\":\"•••••••••0000\",\"licenseNumber\":\"•••••CE70\"}");
        assertThat(mvc.get().uri("/api/v1/drivers/70").with(as("service:x", "ROLE_SERVICE"))).bodyJson().extractingPath("$.phoneNumber").isEqualTo("+919800000000");
        assertThat(mvc.get().uri("/api/v1/drivers?q=ka70").with(STAFF)).bodyJson()
                .isLenientlyEqualTo("{\"items\":[{\"id\":70,\"phoneNumber\":\"•••••••••0000\",\"plateNumber\":\"KA70\",\"documents\":1}],\"more\":false}");
        MvcTestResult revealed = mvc.post().uri("/api/v1/drivers/70/reveal").with(STAFF).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Lost item\"}").exchange();
        assertThat(revealed).hasStatusOk().bodyJson().isLenientlyEqualTo("{\"phoneNumber\":\"+919800000000\",\"licenseNumber\":\"LICENCE70\"}");
        assertThat(mvc.post().uri("/api/v1/drivers/70/reveal").with(STAFF).contentType(MediaType.APPLICATION_JSON).content("{}")).hasStatus(400);
        mvc.get().uri("/api/v1/drivers/70/documents/LICENCE/file").with(STAFF).exchange();
        put(STAFF, "/api/v1/drivers/70/approval", "{\"status\":\"DENIED\",\"note\":\"Blurry photo\"}");
        assertThat(audited("driver:70")).hasSize(3).noneMatch(entry -> entry.contains("+91") || entry.contains("LICENCE70"));
        assertThat(audited("driver:70").getLast()).contains("driver.approval", "\"before\":\"PENDING\",\"after\":\"DENIED\"", "Blurry photo", "\"actorId\":900");
    }

    @Test
    void listsAreSearchedSortedAndExportedOnTheServer() throws Exception {
        for (int i = 80; i < 83; i++) {
            register(i, App.RIDER, "List " + (char) ('A' + i - 80));
        }
        register(83, App.RIDER, "=List D");
        String path = "/api/v1/riders?q=List";
        assertThat(mvc.get().uri(path + "&sort=name&size=2&page=1").with(STAFF)).hasStatusOk().bodyJson().isLenientlyEqualTo("{\"items\":[{\"id\":81},{\"id\":82}],\"page\":1,\"more\":false}");
        assertThat(mvc.get().uri(path + "&sort=-name&size=2").with(STAFF)).bodyJson().isLenientlyEqualTo("{\"items\":[{\"id\":82},{\"id\":81}],\"more\":true}");
        assertThat(mvc.get().uri("/api/v1/riders").param("q", "#82").with(STAFF)).bodyJson().extractingPath("$.items.length()").isEqualTo(1);
        assertThat(mvc.get().uri("/api/v1/riders").param("q", "%").with(STAFF)).bodyJson().extractingPath("$.items.length()").isEqualTo(0);
        assertThat(mvc.get().uri("/api/v1/riders?q=0000").with(STAFF)).bodyJson().extractingPath("$.items.length()").isEqualTo(0); // only a whole phone number
        assertThat(mvc.get().uri(path + "&sort=phone_number").with(STAFF)).hasStatus(400);
        assertThat(mvc.get().uri(path + "&size=500").with(STAFF)).hasStatus(400);
        assertThat(mvc.get().uri(path).with(as("900", "driver:view"))).hasStatus(403);
        assertThat(mvc.get().uri(path).with(rider(80))).hasStatus(403);

        String export = "/api/v1/riders/export?q=List&sort=name";
        assertThat(mvc.get().uri(export).with(STAFF)).hasStatus(403).bodyJson().extractingPath("$.code").isEqualTo("SECOND_FACTOR_NEEDED");
        MvcTestResult file = mvc.get().uri(export).with(as("900", "rider:view", "SECOND_FACTOR")).exchange();
        assertThat(file).hasStatusOk().hasHeader("Content-Disposition", "attachment; filename=\"riders.csv\"");
        assertThat(file.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("id,name,phoneNumber").contains("83,'=List D,").doesNotContain("+91");
        assertThat(audited("riders")).hasSize(1);
    }

    @Test
    void aSuspendedDriverIsNoLongerMatched() {
        register(90, App.DRIVER, "Asha");
        put(driver(90), "/api/v1/drivers/me", details("L90", "P90"));
        uploadAll(90);
        assertThat(mvc.get().uri("/api/v1/drivers?ready=true&status=PENDING&q=90").with(STAFF)).bodyJson().extractingPath("$.items.length()").isEqualTo(1);
        put(STAFF, "/api/v1/drivers/90/approval", "{\"status\":\"APPROVED\"}");
        String last = "select payload from outbox where topic = 'driver.profile' and event_key = '90' order by id desc limit 1";
        updates.onAccountStatusChanged(AccountStatusChanged.of(90L, App.DRIVER, true));
        assertThat(db.sql(last).query(String.class).single()).contains("DENIED");
        assertThat(mvc.get().uri("/api/v1/drivers?suspended=true&q=90").with(STAFF)).bodyJson().isLenientlyEqualTo("{\"items\":[{\"approvalStatus\":\"APPROVED\",\"suspended\":true}]}");
        updates.onAccountStatusChanged(AccountStatusChanged.of(90L, App.DRIVER, false));
        assertThat(db.sql(last).query(String.class).single()).contains("APPROVED");
    }

    private MvcTestResult post(RequestPostProcessor who, String path, String body) {
        return mvc.post().uri(path).with(who).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private MvcTestResult get(RequestPostProcessor who, String path) {
        return mvc.get().uri(path).with(who).exchange();
    }

    @Test
    void driversChooseWhatTheyDrive() {
        register(200, App.DRIVER, "Asha");
        put(driver(200), "/api/v1/drivers/me", details("L200", "P200"));
        assertThat(get(driver(200), "/api/v1/drivers/me")).bodyJson().extractingPath("$.services.length()").isEqualTo(5);
        assertThat(put(driver(200), "/api/v1/drivers/me/services", "{\"services\":[]}")).hasStatus(400);
        assertThat(put(driver(200), "/api/v1/drivers/me/services", "{\"services\":[\"PARCEL\",\"RIDE\"]}")).hasStatusOk().bodyJson().isLenientlyEqualTo("{\"services\":[\"RIDE\",\"PARCEL\"]}");
        assertThat(db.sql("select payload from outbox where topic = 'driver.profile' and event_key = '200' order by id desc limit 1").query(String.class).single())
                .contains("\"services\":[\"RIDE\",\"PARCEL\"]");
        assertThat(put(rider(200), "/api/v1/drivers/me/services", "{\"services\":[\"RIDE\"]}")).hasStatus(403);
    }

    @Test
    void ridersSaveAFewTrustedContacts() throws Exception {
        register(210, App.RIDER, "Asha");
        String path = "/api/v1/riders/me/contacts";
        assertThat(post(rider(210), path, "{\"name\":\"Mum\",\"phoneNumber\":\"call me\"}")).hasStatus(400);
        for (int i = 0; i < 5; i++) {
            assertThat(post(rider(210), path, "{\"name\":\"Mum\",\"phoneNumber\":\"+91980000000" + i + "\"}")).hasStatusOk();
        }
        assertThat(post(rider(210), path, "{\"name\":\"Dad\",\"phoneNumber\":\"+919800000009\"}")).hasStatus(409);
        MvcTestResult renamed = post(rider(210), path, "{\"name\":\"Aunt\",\"phoneNumber\":\"+919800000003\"}");
        assertThat(renamed).hasStatusOk().bodyJson().extractingPath("$.length()").isEqualTo(5);
        Integer aunt = JsonPath.read(renamed.getResponse().getContentAsString(), "$[0].id");
        mvc.delete().uri(path + "/" + aunt).with(rider(211)).exchange();
        assertThat(get(rider(210), path)).bodyJson().extractingPath("$[0].name").isEqualTo("Aunt");
        assertThat(mvc.delete().uri(path + "/" + aunt).with(rider(210))).hasStatus(204);
        assertThat(get(rider(210), path)).bodyJson().extractingPath("$.length()").isEqualTo(4);
    }

    @Test
    void aCompanyIsApprovedByStaffAndRunByItsAdmins() throws Exception {
        for (long id = 220; id < 224; id++) {
            register(id, App.RIDER, "Rider " + id);
        }
        RequestPostProcessor manager = as("901", "rider:view", "rider:manage");
        String path = "/api/v1/businesses";
        String acme = "{\"name\":\"Acme\",\"gstin\":\"07AAACA1234A1Z5\",\"billingAddress\":\"Street 1\"}";
        assertThat(get(rider(220), path + "/me")).hasStatus(204);
        assertThat(post(rider(220), path, acme.replace("07AAACA1234A1Z5", "123"))).hasStatus(400);
        MvcTestResult created = post(rider(220), path, acme.replace("{", "{\"currency\":\"AED\","));
        assertThat(created).hasStatus(201).bodyJson().isLenientlyEqualTo("{\"business\":{\"status\":\"PENDING\",\"currency\":\"AED\"},\"role\":\"ADMIN\"}");
        assertThat(post(rider(220), path, acme)).hasStatus(409);
        Integer id = JsonPath.read(created.getResponse().getContentAsString(), "$.business.id");

        String token = JsonPath.read(post(rider(220), path + "/me/invite", "").getResponse().getContentAsString(), "$.token");
        assertThat(post(rider(221), path + "/join", "{\"token\":\"wrong\"}")).hasStatus(404);
        assertThat(post(rider(221), path + "/join", "{\"token\":\"" + token + "\"}")).hasStatusOk().bodyJson().extractingPath("$.role").isEqualTo("MEMBER");
        post(rider(220), path + "/me/invite", "");
        assertThat(post(rider(222), path + "/join", "{\"token\":\"" + token + "\"}")).hasStatus(404); // replaced
        assertThat(get(rider(221), path + "/me/members")).hasStatus(403);
        assertThat(post(rider(221), path + "/me/invite", "")).hasStatus(403);

        RequestPostProcessor service = as("service:x", "ROLE_SERVICE");
        assertThat(get(service, "/internal/riders/221/business")).bodyJson().isLenientlyEqualTo("{\"businessId\":" + id + ",\"active\":false,\"currency\":\"AED\"}");
        assertThat(get(service, "/internal/riders/223/business")).hasStatus(404);
        assertThat(get(rider(221), "/internal/riders/221/business")).hasStatus(403);
        String approve = "{\"status\":\"ACTIVE\",\"note\":\"Checked\"}";
        assertThat(put(STAFF, path + "/" + id + "/status", approve)).hasStatus(403); // may only look
        assertThat(put(manager, path + "/" + id + "/status", approve)).hasStatusOk();
        assertThat(db.sql("select count(*) from outbox where topic = 'admin.action' and event_key = ?").param("business:" + id).query(Long.class).single()).isEqualTo(1);
        assertThat(get(STAFF, path + "?q=acme&status=ACTIVE")).bodyJson().isLenientlyEqualTo("{\"items\":[{\"name\":\"Acme\",\"members\":2}]}");

        assertThat(put(rider(220), path + "/me/members/221", "{\"role\":\"MEMBER\",\"monthlyLimitPaise\":50000}")).hasStatusOk();
        assertThat(get(service, "/internal/riders/221/business")).bodyJson().isLenientlyEqualTo("{\"active\":true,\"monthlyLimitPaise\":50000}");
        assertThat(put(rider(220), path + "/me/members/223", "{\"role\":\"MEMBER\"}")).hasStatus(404);
        assertThat(put(rider(220), path + "/me/members/220", "{\"role\":\"MEMBER\"}")).hasStatus(409); // the last admin
        assertThat(mvc.delete().uri(path + "/me/members/220").with(rider(220))).hasStatus(409);
        assertThat(mvc.delete().uri(path + "/me/members/220").with(rider(221))).hasStatus(403);
        put(rider(220), path + "/me/members/221", "{\"role\":\"ADMIN\"}");
        assertThat(db.sql("select payload from outbox where topic = 'business.changed' and event_key = ? order by id desc limit 1").param(id.toString()).query(String.class).single())
                .contains("\"adminIds\":[220,221]");
        assertThat(mvc.delete().uri(path + "/me/members/220").with(rider(220))).hasStatus(204);
        assertThat(get(rider(220), path + "/me")).hasStatus(204);
    }

    @Test
    void twoAdminsCannotLeaveAtTheSameTime() throws Exception {
        register(230, App.RIDER, "A");
        register(231, App.RIDER, "B");
        String path = "/api/v1/businesses";
        post(rider(230), path, "{\"name\":\"Duo\",\"billingAddress\":\"Street 1\"}");
        String token = JsonPath.read(post(rider(230), path + "/me/invite", "").getResponse().getContentAsString(), "$.token");
        post(rider(231), path + "/join", "{\"token\":\"" + token + "\"}");
        put(rider(230), path + "/me/members/231", "{\"role\":\"ADMIN\"}");
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Callable<Integer>> both = Stream.of(230L, 231L).<Callable<Integer>>map(id -> () -> mvc.delete().uri(path + "/me/members/" + id).with(rider(id)).exchange().getResponse().getStatus()).toList();
            assertThat(pool.invokeAll(both).stream().map(f -> f.resultNow())).containsExactlyInAnyOrder(204, 409);
        }
    }
}
