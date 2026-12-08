package com.wonday.insurance.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.wonday.insurance.platform.FarmPlatformClient;
import com.wonday.insurance.platform.PlatformVerificationException;
import com.wonday.insurance.support.IntegrationTestSupport;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

class MemberSignupPlatformLinkIntegrationTests extends IntegrationTestSupport {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired IdentityCipher cipher;
    @MockitoBean FarmPlatformClient farm;

    Map<String, Object> input(String login, String nationality) {
        var body = new LinkedHashMap<String, Object>();
        body.put("loginId", login); body.put("name", "가입 연결 근로자"); body.put("password", "Sample1234!");
        body.put("nationalityType", nationality); body.put("phone", "01012345678"); body.put("identityNumber", "9001011234567");
        body.put("platformConsentAccepted", true); body.put("consentVersion", "farm-platform-v1");
        body.put("platformConsentDraft", Map.of("version", "farm-platform-v4-draft", "enabled", true,
            "items", Map.of("1-0", true, "2-0", true, "3-0", true, "4-0", true, "4-1", true)));
        return body;
    }
    String login() { return "link-signup-" + UUID.randomUUID(); }
    void noMember(String login) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member WHERE login_id=?", Long.class, login)).isZero();
    }
    @Test void signupLinksVerifiedWorkerAndEncryptsIdentityAtomically() throws Exception {
        for (var nationality : NationalityType.values()) {
            long workerId = nationality == NationalityType.DOMESTIC ? 810001L : 810002L;
            when(farm.verify(any())).thenAnswer(call -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                return new FarmPlatformClient.VerifiedWorker(workerId, "가입 연결 근로자", "01012345678", nationality);
            });
            String login = login();
            mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(input(login, nationality.name()))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.identityNumber").doesNotExist());
            long memberId = jdbc.queryForObject("SELECT id FROM member WHERE login_id=?", Long.class, login);
            var link = jdbc.queryForMap("SELECT platform_worker_id,consent_version,revoked_at FROM platform_link WHERE member_id=?", memberId);
            assertThat(((Number) link.get("platform_worker_id")).longValue()).isEqualTo(workerId);
            assertThat(link.get("consent_version")).isEqualTo("farm-platform-v1");
            assertThat(link.get("revoked_at")).isNull();
            String encrypted = jdbc.queryForObject("SELECT identity_number_ciphertext FROM member WHERE id=?", String.class, memberId);
            assertThat(cipher.decrypt(memberId, IdentityType.forNationality(nationality), encrypted)).isEqualTo("9001011234567");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member_consent_draft WHERE member_id=?", Long.class, memberId)).isEqualTo(1);
        }
    }
    @Test void mismatchAndUnavailableDoNotCreateMemberOrConsentOrLink() throws Exception {
        for (var failure : new PlatformVerificationException[] {
            new PlatformVerificationException(HttpStatus.NOT_FOUND, "WORKER_IDENTITY_NOT_MATCHED", "private identity"),
            new PlatformVerificationException(HttpStatus.SERVICE_UNAVAILABLE, "FARM_SERVICE_UNAVAILABLE", "private token")
        }) {
            String login = login(); org.mockito.Mockito.doThrow(failure).when(farm).verify(any());
            var result = mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(input(login, "DOMESTIC"))))
                .andExpect(status().is(failure.getStatus().value())).andExpect(jsonPath("$.code").value(failure.getCode())).andReturn();
            assertThat(result.getResponse().getContentAsString()).doesNotContain("private"); noMember(login);
        }
    }
    @Test void alreadyLinkedWorkerRollsBackSecondSignupCompletely() throws Exception {
        when(farm.verify(any())).thenReturn(new FarmPlatformClient.VerifiedWorker(810003, "가입 연결 근로자", "01012345678"));
        String first = login();
        mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(input(first, "DOMESTIC")))).andExpect(status().isCreated());
        long draftCount = jdbc.queryForObject("SELECT COUNT(*) FROM member_consent_draft", Long.class);
        String second = login();
        mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(input(second, "DOMESTIC"))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLATFORM_LINK_CONFLICT"));
        noMember(second);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member_consent_draft", Long.class)).isEqualTo(draftCount);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_link WHERE platform_worker_id=810003", Long.class)).isEqualTo(1);
    }
    @Test void staleConsentOrMissingIdentityCannotCreateMember() throws Exception {
        String login = login(); var body = input(login, "DOMESTIC"); body.put("consentVersion", "farm-platform-v4-draft");
        mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONSENT_VERSION_MISMATCH")); noMember(login);
        body = input(login, "DOMESTIC"); body.remove("phone"); body.remove("identityNumber");
        mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andExpect(status().isBadRequest()); noMember(login);
    }
}
