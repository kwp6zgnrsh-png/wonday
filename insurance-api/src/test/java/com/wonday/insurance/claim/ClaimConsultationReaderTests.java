package com.wonday.insurance.claim;

import static org.assertj.core.api.Assertions.*;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.wonday.insurance.support.IntegrationTestSupport;
import tools.jackson.databind.ObjectMapper;

@Transactional
class ClaimConsultationReaderTests extends IntegrationTestSupport {
    @Autowired ClaimConsultationReader reader;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired ApplicationContext context;
    @Autowired com.wonday.insurance.product.PolicyConsultationReader policies;
    long owner, other, admin, version;
    int sequence;

    @BeforeEach void prepare() {
        owner = member("WORKER"); other = member("WORKER"); admin = member("ADMIN");
        long product = insert("insert into insurance_product(product_code,name,description,status) values (?,'테스트 보험','테스트 설명','ACTIVE')", "AGENT-" + UUID.randomUUID());
        version = insert("""
            insert into product_version(product_id,version_no,sales_start_at,terms_text,premium_terms,eligible_work_groups_json,station_selection_rule,window_rule,index_rules_json,payout_rules_json)
            values (?,1,'2026-01-01','약관','{}','[]','{}','{}','{}','{}')
            """, product);
    }
    @Test void fullApplicationStartsWithAgentDisabledAndNoChatModel() {
        assertThat(context.getBeansOfType(ChatModel.class)).isEmpty();
    }
    @Test void listsOnlyOwnedClaimsWithBoundedKeysetPagination() {
        for (int i = 0; i < 12; i++) claim(owner, owner, "REVIEWING");
        claim(other, other, "REVIEWING");
        var first = reader.list(owner, null);
        assertThat(first.claims()).hasSize(10);
        assertThat(first.hasMore()).isTrue();
        var second = reader.list(owner, first.nextBeforeClaimId());
        assertThat(second.claims()).hasSize(2);
        assertThat(second.hasMore()).isFalse();
        assertThat(first.claims()).extracting(ClaimConsultationReader.Claim::id)
            .doesNotContainAnyElementsOf(second.claims().stream().map(ClaimConsultationReader.Claim::id).toList());
    }
    @Test void bothContractAndEventOwnershipAreRequiredBeforeReadingAnyDecisionOrPayment() {
        var foreign = claim(other, other, "APPROVED");
        var mixed = claim(owner, other, "APPROVED");
        for (long id : new long[]{foreign.id(), mixed.id(), Long.MAX_VALUE}) {
            assertThatThrownBy(() -> reader.progress(owner, id)).isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(404));
            assertThatThrownBy(() -> reader.decision(owner, id)).isInstanceOf(ResponseStatusException.class);
            assertThatThrownBy(() -> reader.payment(owner, id)).isInstanceOf(ResponseStatusException.class);
        }
        assertThat(reader.list(owner, null).claims()).isEmpty();
    }
    @Test void returnsOnlyLatestStoredRejectionAndHoldReasonWithoutRawWorkData() {
        var rejected = claim(owner, owner, "REJECTED");
        history(rejected.id(), "REJECT", "REJECTED", "이전 사유");
        history(rejected.id(), "REJECT", "REJECTED", "보장 기간 밖의 근무입니다.");
        var decision = reader.decision(owner, rejected.id());
        assertThat(decision.rejectionReason()).isEqualTo("보장 기간 밖의 근무입니다.");
        assertThat(decision.approval()).isNull();
        var held = claim(owner, owner, "ON_HOLD");
        history(held.id(), "HOLD", "ON_HOLD", "기상 자료 확인 중");
        var progress = reader.progress(owner, held.id());
        assertThat(progress.holdReason()).isEqualTo("기상 자료 확인 중");
        assertThat(progress.claim().workDate()).isEqualTo("2026-12-01");
        assertThat(json.writeValueAsString(progress)).doesNotContain("workerId", "agreedWorkLocation", "private-location", "memberId");
    }
    @Test void frozenApprovalIsUsedInsteadOfCurrentModelOrChangedPayoutTableAndReadsDoNotPay() {
        var f = claim(owner, owner, "APPROVED");
        long assessment = assessment(f);
        long band = insert("""
            insert into claim_payout_band(product_version_id,work_group_id,target_index,score_from,score_to,amount_krw,rule_version)
            values (?,'OPEN_FIELD_HARVEST','R1',0,100,100000,'original-rule')
            """, version);
        String snapshot = "{\"assessmentId\":" + assessment + ",\"targetIndex\":\"R1\",\"score\":60,\"amount\":50000,\"ruleVersion\":\"frozen-v1\",\"scheduledAmount\":100000,\"annualLimit\":200000,\"annualRemaining\":50000}";
        jdbc.update("insert into claim_approval(claim_case_id,assessment_id,payout_band_id,approved_by,amount_krw,decision_snapshot,reason,approved_at) values (?,?,?,?,50000,?,'심사 완료','2026-12-02')",
            f.id(), assessment, band, admin, snapshot);
        jdbc.update("update claim_payout_band set amount_krw=999999,rule_version='changed-rule' where id=?", band);
        var decision = reader.decision(owner, f.id());
        assertThat(decision.approval().amount()).isEqualTo(50000);
        assertThat(decision.approval().ruleVersion()).isEqualTo("frozen-v1");
        assertThat(decision.approval().score()).isEqualByComparingTo("60");
        assertThat(decision.approval().annualRemaining()).isEqualTo(50000);
        var payment = reader.payment(owner, f.id());
        assertThat(payment.paymentRecordExists()).isFalse();
        assertThat(payment.paidAt()).isNull();
        assertThat(jdbc.queryForObject("select count(*) from insurance_payout where claim_case_id=?", Long.class, f.id())).isZero();
        assertThat(jdbc.queryForObject("select status from claim_case where id=?", String.class, f.id())).isEqualTo("APPROVED");
    }
    @Test void paymentStatusIsReadSeparatelyAndBankIdentifiersAreExcluded() {
        var f = claim(owner, owner, "APPROVED");
        long assessment = assessment(f);
        jdbc.update("""
            insert into insurance_payout(claim_case_id,approved_assessment_id,amount,currency,status,external_member_id,destination_account_ref,grant_ref,requested_at)
            values (?,?,50000,'KRW','CONFIRMING',?,'22222222-2222-4222-8222-222222222222','33333333-3333-4333-8333-333333333333','2026-12-02')
            """, f.id(), assessment, Long.toString(owner));
        var payment = reader.payment(owner, f.id());
        assertThat(payment.paymentStatus()).isEqualTo("CONFIRMING");
        assertThat(payment.paidAt()).isNull();
        assertThat(json.writeValueAsString(payment)).doesNotContain("transactionRef", "11111111-1111-4111-8111-111111111111", "accountRef");
        jdbc.update("update insurance_payout set status='PAID',paid_at='2026-12-03 00:00:00',transaction_ref='11111111-1111-4111-8111-111111111111',insurer_account_ref='44444444-4444-4444-8444-444444444444' where claim_case_id=?", f.id());
        assertThat(reader.payment(owner, f.id()).paidAt()).isEqualTo("2026-12-03T09:00:00+09:00");
    }
    @Test void databaseRoleChangeIsCheckedByEveryToolReader() {
        var f = claim(owner, owner, "REVIEWING");
        jdbc.update("update member set role='ADMIN' where id=?", owner);
        assertThatThrownBy(() -> reader.progress(owner, f.id())).isInstanceOfSatisfying(ResponseStatusException.class,
            e -> assertThat(e.getStatusCode().value()).isEqualTo(403));
    }

    @Test void policySearchUsesContractVersionEvenAfterNewerVersionAppears() {
        var owned=claim(owner,owner,"REJECTED");
        jdbc.update("update product_version set terms_text='제1조(기존 약관) 가입 당시 조항' where id=?",version);
        jdbc.update("""
            insert into product_version(product_id,version_no,sales_start_at,terms_text,premium_terms,eligible_work_groups_json,station_selection_rule,window_rule,index_rules_json,payout_rules_json)
            select product_id,2,'2026-01-01','다른 최신 약관','{}','[]','{}','{}','{}','{}' from product_version where id=?
            """,version);
        var doc=policies.resolve(owner,owned.id(),999999L);
        assertThat(doc.productVersionId()).isEqualTo(version);
        assertThat(doc.text()).contains("가입 당시").doesNotContain("최신");
        assertThatThrownBy(()->policies.resolve(other,owned.id(),null)).isInstanceOf(ResponseStatusException.class);
        var mismatch=claim(owner,other,"REVIEWING");
        assertThatThrownBy(()->policies.resolve(owner,mismatch.id(),null)).isInstanceOf(ResponseStatusException.class);
    }

    private long member(String role) {
        return insert("insert into member(login_id,password_hash,name,role) values (?,'unused-test-hash','상담 검증',?)", "agent-" + UUID.randomUUID(), role);
    }
    private record Fixture(long id, long eventId) {}
    private Fixture claim(long contractOwner, long eventOwner, String status) {
        int assignment = ++sequence;
        var links = jdbc.queryForList("select id from platform_link where member_id=? and revoked_at is null", Long.class, eventOwner);
        long link = links.isEmpty() ? insert("insert into platform_link(member_id,platform_worker_id,consent_version,consented_at) values (?,?,'v1','2026-11-01')", eventOwner, 10000L + eventOwner) : links.getFirst();
        var contracts = jdbc.queryForList("select id from insurance_contract where member_id=? and product_version_id=?", Long.class, contractOwner, version);
        long contract = contracts.isEmpty() ? insert("insert into insurance_contract(member_id,product_version_id,accepted_at,coverage_from,coverage_to,status) values (?,?,'2026-11-01','2026-11-01','2027-02-01','ACTIVE')", contractOwner, version) : contracts.getFirst();
        String work = "{\"agreedWorkDate\":\"2026-12-01\",\"workerId\":987654321,\"agreedWorkLocation\":\"private-location\"}";
        long event = insert("""
            insert into platform_work_event(platform_link_id,source_change_id,source_version,platform_assignment_id,event_type,reason_code,reason_detail,occurred_at,source_updated_at,received_at,intake_next_attempt_at,source_payload,work_snapshot)
            values (?,?,'1',?,'CANCELLED','WEATHER','기상 취소','2026-12-01','2026-12-01','2026-12-01','2026-12-01','{}',?)
            """, link, assignment + 100000L, assignment, work);
        long claim = insert("insert into claim_case(contract_id,platform_assignment_id,trigger_event_id,opened_via,work_snapshot,status,opened_at,updated_at) values (?,?,?,'AUTO',?,?,'2026-12-01','2026-12-02')",
            contract, assignment, event, work, status);
        return new Fixture(claim, event);
    }
    private long assessment(Fixture f) {
        long station = jdbc.queryForObject("select id from weather_station order by id limit 1", Long.class);
        return insert("""
            insert into risk_assessment(claim_case_id,revision_no,work_event_id,station_id,window_start_at,window_end_at,weather_features_json,data_quality_json,rule_version,index_results_json,calculated_amount,decision_reason,calculated_at)
            values (?,1,?,?,'2026-12-01','2026-12-02','{}','{}','current-model','{"score":99}',999999,'현재 계산','2026-12-02')
            """, f.id(), f.eventId(), station);
    }
    private void history(long id, String action, String status, String reason) {
        jdbc.update("insert into claim_history(claim_case_id,actor_id,action,from_status,to_status,reason,created_at) values (?,? ,?,'REVIEWING',?,?,'2026-12-02')", id, admin, action, status, reason);
    }
    private long insert(String sql, Object... values) {
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
            return statement;
        }, key);
        return key.getKey().longValue();
    }
}
