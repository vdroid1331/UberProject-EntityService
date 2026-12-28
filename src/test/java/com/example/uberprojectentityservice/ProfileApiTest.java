package com.example.uberprojectentityservice;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestDatabase.class)
class ProfileApiTest {

    @Autowired
    private MockMvcTester mvc;

    private MvcTestResult put(String path, String json) {
        return mvc.put().uri(path).contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private static String driver(String licence, String plate) {
        return """
                {"name":"Asha","phoneNumber":"98","licenseNumber":"%s","aadhaarNumber":"secret-id",
                 "car":{"plateNumber":"%s","brand":"Tata","model":"Nexon","carType":"SUV","color":"Blue"}}
                """.formatted(licence, plate);
    }

    @Test
    void savingARiderTwiceUpdatesIt() {
        assertThat(put("/api/v1/riders/1", "{\"name\":\"A\",\"phoneNumber\":\"1\"}")).hasStatusOk();
        assertThat(put("/api/v1/riders/1", "{\"name\":\"B\",\"phoneNumber\":\"1\"}")).hasStatusOk();
        assertThat(mvc.get().uri("/api/v1/riders/1")).hasStatusOk().bodyJson().extractingPath("$.name").isEqualTo("B");
    }

    @Test
    void newDriversWaitForApprovalAndTheAadhaarNumberIsNeverReturned() {
        MvcTestResult result = put("/api/v1/drivers/10", driver("L10", "P10"));
        assertThat(result).hasStatusOk().bodyJson().extractingPath("$.approvalStatus").isEqualTo("PENDING");
        assertThat(result).bodyJson().extractingPath("$.car.plateNumber").isEqualTo("P10");
        assertThat(result).bodyText().doesNotContain("secret-id");
    }

    @Test
    void aLicenceBelongsToOneDriver() {
        assertThat(put("/api/v1/drivers/20", driver("L20", "P20"))).hasStatusOk();
        assertThat(put("/api/v1/drivers/21", driver("L20", "P21"))).hasStatus(409);
    }

    @Test
    void errorsUseProblemDetail() {
        assertThat(mvc.get().uri("/api/v1/riders/999")).hasStatus(404)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(put("/api/v1/riders/1", "{\"name\":\"\"}")).hasStatus(400)
                .bodyJson().extractingPath("$.errors.phoneNumber").isNotNull();
    }
}
