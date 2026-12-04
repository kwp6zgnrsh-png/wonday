package com.wonday.farm.application.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import java.time.Instant;
import java.util.List;
import com.wonday.farm.application.dto.ApplicationWithdrawalResponse;
import com.wonday.farm.application.exception.ApplicationErrorHandler;
import com.wonday.farm.application.exception.ApplicationException;
import com.wonday.farm.application.service.ApplicationWithdrawalService;
import com.wonday.farm.auth.FarmPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

// standalone MVC 단위 테스트. 실제 인증/CSRF 필터 체인·DB는 실행하지 않는다.
class ApplicationWithdrawalApiTest {
    ApplicationWithdrawalService service=mock(ApplicationWithdrawalService.class);
    MockMvc mvc=MockMvcBuilders.standaloneSetup(new ApplicationWithdrawalApi(service))
        .setControllerAdvice(new ApplicationErrorHandler())
        .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
    @BeforeEach void login(){
        var worker=mock(FarmPrincipal.class);when(worker.memberId()).thenReturn(5L);
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(worker,null,List.of()));
    }
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    @Test void bodylessPostReturnsStoredReceiptAndNoStore() throws Exception {
        var receipt=new ApplicationWithdrawalResponse(301,101,201,1,"WITHDRAWN",Instant.parse("2026-12-03T01:00:00Z"));
        when(service.withdraw(5,301)).thenReturn(receipt);
        var response=mvc.perform(post("/api/me/applications/301/withdrawal")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(response.getContentAsString()).contains("\"status\":\"WITHDRAWN\"");
        verify(service).withdraw(5,301);
    }
    @Test void previewUsesPrincipalAndDoesNotCallMutation() throws Exception {
        mvc.perform(get("/api/me/applications/301/withdrawal")).andReturn();
        verify(service).preview(5,301);verify(service,never()).withdraw(anyLong(),anyLong());
    }
    @Test void invalidIdDoesNotCallService() throws Exception {
        var response=mvc.perform(post("/api/me/applications/9223372036854775808/withdrawal")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(400);verifyNoInteractions(service);
    }
    @Test void ownershipErrorDoesNotDiscloseOtherMemberData() throws Exception {
        when(service.withdraw(5,301)).thenThrow(new ApplicationException(HttpStatus.NOT_FOUND,"APPLICATION_NOT_FOUND","본인의 지원 내역을 찾을 수 없습니다."));
        var response=mvc.perform(post("/api/me/applications/301/withdrawal")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(404);assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
    }

    // 아래는 검증자 보강(2026-12-03).
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"0","-1","01","+1","1.5","abc","1e3","٣","12345678901234567890"})
    void malformedIdIs400ForBothMethods(String id) throws Exception {
        for(var r:List.of(post("/api/me/applications/{id}/withdrawal",id),get("/api/me/applications/{id}/withdrawal",id))){
            var response=mvc.perform(r).andReturn().getResponse();
            assertThat(response.getStatus()).isEqualTo(400);assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        }
        verifyNoInteractions(service);
    }
    @Test void bodyAndParametersCannotChangeTargetOrWorker() throws Exception {
        mvc.perform(post("/api/me/applications/301/withdrawal?workerId=9").contentType("application/json").content("{\"workerId\":9,\"applicationId\":302,\"withdrawnAt\":\"2020-01-01T00:00:00Z\"}")).andReturn();
        verify(service).withdraw(5,301);verifyNoMoreInteractions(service);
    }
    @Test void missingPrincipalIs403() throws Exception {
        SecurityContextHolder.clearContext();
        for(var r:List.of(post("/api/me/applications/301/withdrawal"),get("/api/me/applications/301/withdrawal")))assertThat(mvc.perform(r).andReturn().getResponse().getStatus()).isEqualTo(403);
        verifyNoInteractions(service);
    }
    @Test void previewJsonMatchesFrontendTimeContract() throws Exception {
        when(service.preview(5,301)).thenReturn(new ApplicationWithdrawalResponse.Preview(301,101,201,1,"가상 공고",java.time.LocalDate.parse("2026-12-10"),
            java.time.LocalDateTime.parse("2026-12-10T09:00:00"),java.time.LocalDateTime.parse("2026-12-10T17:00:00"),"GMT+9",true,null,Instant.parse("2026-12-03T01:00:00Z"),null));
        var r=mvc.perform(get("/api/me/applications/301/withdrawal")).andReturn().getResponse();
        assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(r.getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).contains("\"plannedStartAt\":\"2026-12-10T09:00:00\"","\"workDate\":\"2026-12-10\"","\"asOf\":\"2026-12-03T01:00:00Z\"","\"unavailableReason\":null","\"receipt\":null","\"canWithdraw\":true");
    }
    @Test void receiptJsonHasExactFieldsAndMicros() throws Exception {
        when(service.withdraw(5,301)).thenReturn(new ApplicationWithdrawalResponse(301,101,201,2,"WITHDRAWN",Instant.parse("2026-12-03T01:02:03.123456Z")));
        assertThat(mvc.perform(post("/api/me/applications/301/withdrawal")).andReturn().getResponse().getContentAsString())
            .isEqualTo("{\"applicationId\":301,\"jobPostingId\":101,\"workScheduleId\":201,\"applicationRound\":2,\"status\":\"WITHDRAWN\",\"withdrawnAt\":\"2026-12-03T01:02:03.123456Z\"}");
    }
    @Test void errorsUseFixedCodesWithoutInternalText() throws Exception {
        var cases=new java.util.LinkedHashMap<RuntimeException,String>();
        cases.put(ApplicationException.conflict("APPLICATION_ALREADY_SELECTED","안내"),"409 APPLICATION_ALREADY_SELECTED");
        cases.put(new org.springframework.security.access.AccessDeniedException("SECRET"),"403 WORKER_ROLE_REQUIRED");
        cases.put(new org.springframework.dao.DataIntegrityViolationException("SECRET"),"409 APPLICATION_CONFLICT");
        cases.put(new org.springframework.dao.CannotAcquireLockException("SECRET"),"503 ");
        cases.put(new IllegalStateException("SECRET"),"500 INTERNAL_SERVER_ERROR");
        for(var c:cases.entrySet()){
            reset(service);when(service.withdraw(5,301)).thenThrow(c.getKey());
            var r=mvc.perform(post("/api/me/applications/301/withdrawal")).andReturn().getResponse();var p=c.getValue().split(" ",2);
            assertThat(r.getStatus()).isEqualTo(Integer.parseInt(p[0]));assertThat(r.getContentAsString()).contains(p[1]).doesNotContain("SECRET");
            assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
        }
    }
    @Test void otherMethodsAreNotMapped() throws Exception {
        for(var r:List.of(put("/api/me/applications/301/withdrawal"),delete("/api/me/applications/301/withdrawal"),patch("/api/me/applications/301/withdrawal")))
            assertThat(mvc.perform(r).andReturn().getResponse().getStatus()).isGreaterThanOrEqualTo(400);
        verifyNoInteractions(service);
    }
}
