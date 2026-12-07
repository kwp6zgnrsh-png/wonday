package com.wonday.insurance.claim;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.wonday.insurance.platform.PlatformClaimEvents;
import com.wonday.insurance.platform.PlatformVerificationException;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import com.wonday.insurance.work.WorkGroupId;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Tag("integration")
@SpringBootTest(properties = {"insurance.claim-intake.enabled=true", "insurance.claim-intake.delay-ms=3600000",
	"insurance.farm.service-token=test-service-token"})
@AutoConfigureMockMvc
@Import(ClaimIntakeTests.FarmTestConfiguration.class)
class ClaimIntakeTests {
	@Autowired ClaimIntakeService intake;
	@Autowired ClaimIntakeScheduler scheduler;
	@Autowired ManualCancellationBatchService manualBatch;
	@MockitoSpyBean com.wonday.insurance.platform.ManualWorkChangeCollection manualCollection;
	@Autowired ClaimRepository claims;
	@MockitoSpyBean PlatformClaimEvents source;
	@Autowired EntityManager entities;
	@Autowired PlatformTransactionManager transactionManager;
	@Autowired ObjectMapper json;
	@Autowired MockMvc mvc;
	@Autowired PasswordEncoder passwords;
	@Autowired FarmStub farm;
	@Autowired ApplicationContext context;
	@Autowired DataSource dataSource;
	@MockitoBean Clock clock;
	@MockitoSpyBean ClaimHistoryRepository history;
	@MockitoSpyBean ClaimWeatherStationRepository stationSelections;
	private Account owner;
	private long linkId;
	private long contractId;
	private long versionId;
	private static final String PASSWORD = "Password!123";
	private static final Instant NOW = Instant.parse("2026-11-25T00:00:00Z");
	private static final OffsetDateTime CANCELLED = OffsetDateTime.parse("2026-11-24T07:00:00+09:00");
	private static final OffsetDateTime START = OffsetDateTime.parse("2026-11-24T08:00:00+09:00");

	@BeforeEach
	void prepare() {
		farm.server().reset();
		when(clock.instant()).thenReturn(NOW);
		when(clock.getZone()).thenReturn(ZoneOffset.UTC);
		tx(() -> {
			for (String entity : List.of("ClaimHistory", "ClaimCase", "PlatformWorkEvent", "PlatformWorkCursor",
				"InsuranceContract", "PlatformLink", "ProductVersion", "InsuranceProduct", "Member")) {
				entities.createQuery("delete from " + entity).executeUpdate();
			}
			owner = account("WORKER");
			versionId = product("DEMO");
			linkId = link(owner.id(), 77);
			contractId = contract(owner.id(), versionId,
				LocalDateTime.of(2026, 11, 1, 0, 0), LocalDateTime.of(2026, 12, 1, 0, 0), "ACTIVE");
			return null;
		});
	}

	@AfterEach
	void verifyFarmRequests() {
		farm.server().verify();
	}

	@Test
	void schedulerCreatesClaimHistoryAndProcessingProgressForStoredEvent() {
		long eventId = event(9001, "1", 7001, CANCELLED, snapshot(7001, START), "CANCELLED", "WEATHER");
		scheduler.run();
		assertThat(claims.count()).isEqualTo(1);
		ClaimCase claim = claims.findAll().getFirst();
		assertThat(claim.getContractId()).isEqualTo(contractId);
		assertThat(claim.getAssignmentId()).isEqualTo(7001);
		assertThat(claim.getTriggerEventId()).isEqualTo(eventId);
		assertThat(claim.getStatus()).isEqualTo("REVIEWING");
		assertThat(claim.getOpenedVia()).isEqualTo("AUTO");
		assertThat(json.readTree(claim.getWorkSnapshot()).get("agreedDailyWage").asLong()).isEqualTo(120000);
		assertThat(claim.getOpenedAt()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
		assertThat(history.count()).isEqualTo(1);
		assertThat(result(eventId)).isEqualTo("RECEIVED");
		assertThat(source.pendingIds()).isEmpty();
	}

	@Test
	void pollingAndIntakeSchedulersConnectThroughPersistedEvents() {
		expectPollingPage(null, "complete", 9001, 7001, snapshotWithCoordinates(7001, START));
		ReflectionTestUtils.invokeMethod(context.getBean("workChangePollingService"), "pollPage", linkId);
		long eventId = tx(() -> entities.createQuery("select e.id from PlatformWorkEvent e", Long.class).getSingleResult());
		PlatformClaimEvents.Work work = tx(() -> source.verifiedWork(source.lockPending(eventId)));
		assertThat(work.latitude()).isEqualByComparingTo("37.123456");
		assertThat(work.longitude()).isEqualByComparingTo("127.654321");
		scheduler.run();

		assertThat(claims.count()).isEqualTo(1);
		assertThat(history.count()).isEqualTo(1);
		var saved = json.readTree(claims.findAll().getFirst().getWorkSnapshot());
		assertThat(saved.get("agreedLatitude").decimalValue()).isEqualByComparingTo("37.123456");
		assertThat(saved.get("agreedLongitude").decimalValue()).isEqualByComparingTo("127.654321");
		assertThat(source.pendingIds()).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(WorkGroupId.class)
	void receivesAndPersistsEachGroupThenReturnsItToOwnerAndAdmin(WorkGroupId group) throws Exception {
		ObjectNode work = snapshotWithCoordinates(7001, START).put("agreedWorkGroupId", group.name());
		expectPollingPage(null, "c1", 9001, 7001, work);
		ReflectionTestUtils.invokeMethod(context.getBean("workChangePollingService"), "pollPage", linkId);
		String eventSnapshot = tx(() -> entities.createQuery("select e.workSnapshot from PlatformWorkEvent e", String.class).getSingleResult());
		assertThat(json.readTree(eventSnapshot).get("agreedWorkGroupId").stringValue()).isEqualTo(group.name());
		scheduler.run();
		ClaimCase claim = claims.findAll().getFirst();
		assertThat(claim.getWorkSnapshot()).isEqualTo(eventSnapshot);
		mvc.perform(get("/api/claims/{id}", claim.getId()).session(login(owner)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.work.agreedWorkGroupId").value(group.name()))
			.andExpect(jsonPath("$.work.agreedStartAt").value("2026-11-24T08:00:00+09:00"));
		Account admin = tx(() -> account("ADMIN"));
		mvc.perform(get("/api/admin/claims/{id}", claim.getId()).session(login(admin)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.work.agreedWorkGroupId").value(group.name()));
		assertThat(claims.findById(claim.getId()).orElseThrow().getWorkSnapshot()).isEqualTo(eventSnapshot);
	}

	@ParameterizedTest
	@ValueSource(strings = {"omitted", "null"})
	void legacyGroupStaysUnknownAcrossIntakeDetailsAndLaterVersions(String shape) throws Exception {
		ObjectNode work = snapshotWithCoordinates(7001, START);
		if (shape.equals("null")) work.putNull("agreedWorkGroupId");
		long first = event(9001, "1", 7001, CANCELLED, work, "CANCELLED", "WEATHER");
		assertThat(intake.process(first)).isEqualTo("RECEIVED");
		ClaimCase claim = claims.findAll().getFirst();
		String original = claim.getWorkSnapshot();
		// 이후 버전에 작업군이 추가되어도 최초 접수 약정은 소급 보완하지 않는다.
		long later = event(9001, "2", 7001, CANCELLED,
			work.deepCopy().put("agreedWorkGroupId", "FACILITY_HARVEST"), "CANCELLED", "WEATHER");
		assertThat(intake.process(later)).isEqualTo("ALREADY_RECEIVED");
		mvc.perform(get("/api/claims/{id}", claim.getId()).session(login(owner)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.work").value(org.hamcrest.Matchers.hasKey("agreedWorkGroupId")))
			.andExpect(jsonPath("$.work.agreedWorkGroupId").isEmpty());
		Account admin = tx(() -> account("ADMIN"));
		mvc.perform(get("/api/admin/claims/{id}", claim.getId()).session(login(admin)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.work.agreedWorkGroupId").isEmpty());
		ClaimCase retained = claims.findById(claim.getId()).orElseThrow();
		assertThat(retained.getWorkSnapshot()).isEqualTo(original);
		assertThat(retained.getTriggerEventId()).isEqualTo(first);
		assertThat(claims.count()).isEqualTo(1);
	}

	@Test
	void laterVersionCannotReplaceAnAlreadyCapturedGroup() {
		long first = event(9001, "1", 7001, CANCELLED,
			snapshot(7001, START).put("agreedWorkGroupId", "OPEN_FIELD_HARVEST"), "CANCELLED", "WEATHER");
		intake.process(first);
		long later = event(9001, "2", 7001, CANCELLED,
			snapshot(7001, START).put("agreedWorkGroupId", "FACILITY_HARVEST"), "CANCELLED", "WEATHER");
		assertThat(intake.process(later)).isEqualTo("ALREADY_RECEIVED");
		assertThat(json.readTree(claims.findAll().getFirst().getWorkSnapshot()).get("agreedWorkGroupId").stringValue())
			.isEqualTo("OPEN_FIELD_HARVEST");
		assertThat(history.count()).isEqualTo(1);
	}

	@Test
	void invalidGroupKeepsStoredEventsAndRetriesFromTheSavedCursor() {
		Object poller = context.getBean("workChangePollingService");
		expectPollingPage(null, "c1", 9001, 7001, snapshot(7001, START));
		ObjectNode invalid = snapshot(7002, START).put("agreedWorkGroupId", "UNKNOWN");
		expectPollingPage("c1", "c2", 9002, 7002, invalid);
		expectPollingPage("c1", "c2", 9002, 7002, invalid.deepCopy().put("agreedWorkGroupId", "OPEN_FIELD_HARVEST"));
		ReflectionTestUtils.invokeMethod(poller, "pollPage", linkId);
		assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(poller, "pollPage", linkId))
			.isInstanceOf(PlatformVerificationException.class);
		assertThat(storedCursor()).isEqualTo("c1");
		assertThat(tx(() -> entities.createQuery("select count(e) from PlatformWorkEvent e", Long.class).getSingleResult())).isEqualTo(1);
		ReflectionTestUtils.invokeMethod(poller, "pollPage", linkId);
		assertThat(storedCursor()).isEqualTo("c2");
		scheduler.run();
		assertThat(claims.count()).isEqualTo(2);
	}

	@Test
	void duplicateDeliveryDoesNotRefetchOrReplaceTheCapturedGroup() {
		Object poller = context.getBean("workChangePollingService");
		expectPollingPage(null, "c1", 9001, 7001,
			snapshot(7001, START).put("agreedWorkGroupId", "OPEN_FIELD_HARVEST"));
		ReflectionTestUtils.invokeMethod(poller, "pollPage", linkId);
		scheduler.run();
		farm.server().verify();
		farm.server().reset();
		String original = claims.findAll().getFirst().getWorkSnapshot();
		String change = tx(() -> entities.createQuery("select e.sourcePayload from PlatformWorkEvent e", String.class).getSingleResult());
		ObjectNode page = json.createObjectNode().put("workerId", 77).put("nextCursor", "c2").put("hasMore", false);
		page.putArray("items").add(json.readTree(change));
		// 같은 변경 ID·버전은 변경 목록만 받는다. 상세를 재조회하면 예상하지 않은 요청으로 테스트가 실패한다.
		farm.server().expect(requestTo("http://farm.test/api/internal/insurance/workers/77/work-changes?cursor=c1&limit=100"))
			.andRespond(withSuccess(json.writeValueAsString(page), MediaType.APPLICATION_JSON));
		ReflectionTestUtils.invokeMethod(poller, "pollPage", linkId);
		scheduler.run();
		assertThat(storedCursor()).isEqualTo("c2");
		assertThat(claims.count()).isEqualTo(1);
		assertThat(history.count()).isEqualTo(1);
		assertThat(claims.findAll().getFirst().getWorkSnapshot()).isEqualTo(original);
	}

	@Test
	void invalidCoordinatesKeepSavedCursorThenRetrySucceeds() {
		ObjectNode invalid = snapshotWithCoordinates(7002, START);
		invalid.remove("agreedLongitude");
		expectPollingPage(null, "c1", 9001, 7001, snapshotWithCoordinates(7001, START));
		expectPollingPage("c1", "c2", 9002, 7002, invalid);
		expectPollingPage("c1", "c2", 9002, 7002, snapshotWithCoordinates(7002, START));
		Object poller = context.getBean("workChangePollingService");

		ReflectionTestUtils.invokeMethod(poller, "pollPage", linkId);
		scheduler.run();
		assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(poller, "pollPage", linkId))
			.isInstanceOf(PlatformVerificationException.class);
		assertThat(tx(() -> entities.createQuery("select count(e) from PlatformWorkEvent e", Long.class)
			.getSingleResult())).isEqualTo(1);
		assertThat(storedCursor()).isEqualTo("c1");
		assertThat(claims.count()).isEqualTo(1);

		ReflectionTestUtils.invokeMethod(poller, "pollPage", linkId);
		scheduler.run();
		assertThat(storedCursor()).isEqualTo("c2");
		assertThat(claims.count()).isEqualTo(2);
		assertThat(history.count()).isEqualTo(2);
		assertThat(source.pendingIds()).isEmpty();
	}

	@Test
	void coordinateFreeStoredSnapshotIsPreservedAndIntakeContinues() throws Exception {
		ObjectNode originalWork = snapshot(7001, START);
		long eventId = event(9001, "1", 7001, CANCELLED, originalWork, "CANCELLED", "WEATHER");
		String originalSnapshot = tx(() -> entities.createQuery("select e.workSnapshot from PlatformWorkEvent e where e.id = :id", String.class)
			.setParameter("id", eventId).getSingleResult());
		PlatformClaimEvents.Work work = tx(() -> source.verifiedWork(source.lockPending(eventId)));
		assertThat(work.latitude()).isNull();
		assertThat(work.longitude()).isNull();
		assertThat(work.snapshot()).isEqualTo(originalSnapshot);
		assertThat(intake.process(eventId)).isEqualTo("RECEIVED");
		assertThat(stationSelections.count()).isZero();
		assertThat(claims.findAll().getFirst().getWorkSnapshot()).isEqualTo(originalSnapshot);
		assertThat(tx(() -> entities.createQuery("select e.workSnapshot from PlatformWorkEvent e where e.id = :id", String.class)
			.setParameter("id", eventId).getSingleResult())).isEqualTo(originalSnapshot)
			.doesNotContain("agreedLatitude", "agreedLongitude");
		mvc.perform(get("/api/claims/{id}", claims.findAll().getFirst().getId()).session(login(owner)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.work.agreedLatitude").doesNotExist())
			.andExpect(jsonPath("$.work.agreedLongitude").doesNotExist());
	}

	@Test
	void laterVersionDoesNotReplaceOriginalCoordinates() {
		long first = event(9001, "1", 7001, CANCELLED, snapshotWithCoordinates(7001, START), "CANCELLED", "WEATHER");
		intake.process(first);
		var firstSelection = stationSelections.selection(claims.findAll().getFirst().getId()).orElseThrow();
		assertThat(firstSelection.getStationCode()).isNotBlank();
		ObjectNode changedWork = snapshotWithCoordinates(7001, START)
			.put("agreedLatitude", new BigDecimal("38.123456")).put("agreedLongitude", new BigDecimal("128.654321"));
		long revised = event(9001, "2", 7001, CANCELLED, changedWork, "CANCELLED", "WEATHER");

		assertThat(intake.process(revised)).isEqualTo("ALREADY_RECEIVED");
		assertThat(claims.count()).isEqualTo(1);
		assertThat(history.count()).isEqualTo(1);
		var saved = json.readTree(claims.findAll().getFirst().getWorkSnapshot());
		assertThat(saved.get("agreedLatitude").decimalValue()).isEqualByComparingTo("37.123456");
		assertThat(saved.get("agreedLongitude").decimalValue()).isEqualByComparingTo("127.654321");
		assertThat(claims.findAll().getFirst().getTriggerEventId()).isEqualTo(first);
		var retained = stationSelections.selection(claims.findAll().getFirst().getId()).orElseThrow();
		assertThat(retained.getStationId()).isEqualTo(firstSelection.getStationId());
		assertThat(retained.getDistanceMeters()).isEqualByComparingTo(firstSelection.getDistanceMeters());
		assertThat(retained.getSelectedAt()).isEqualTo(firstSelection.getSelectedAt());
	}

	@Test void stationSaveFailureRollsBackTheEntireIntakeAndTheSchedulerRetries() {
		long eventId = event(9001, "1", 7001, CANCELLED, snapshotWithCoordinates(7001, START), "CANCELLED", "WEATHER");
		doThrow(new IllegalStateException("temporary station save failure")).when(stationSelections).saveAndFlush(any());
		scheduler.run();
		assertThat(claims.count()).isZero(); assertThat(history.count()).isZero(); assertThat(stationSelections.count()).isZero();
		assertThat(result(eventId)).isEqualTo("RETRY_PENDING");
		reset(stationSelections);
		when(clock.instant()).thenReturn(NOW.plusSeconds(61));
		scheduler.run();
		assertThat(claims.count()).isEqualTo(1); assertThat(history.count()).isEqualTo(1); assertThat(stationSelections.count()).isEqualTo(1);
		assertThat(result(eventId)).isEqualTo("RECEIVED");
	}

	@ParameterizedTest
	@CsvSource({"EARLY_ENDED,WEATHER,NOT_CANCELLED", "CANCELLED,FARM_CIRCUMSTANCES,NON_WEATHER_REASON",
		"CANCELLED,OTHER,NON_WEATHER_REASON"})
	void excludesNonCoveredChangeTypesAndReasons(String type, String reason, String expected) {
		long eventId = event(9001, "1", 7001, CANCELLED, null, type, reason);
		assertThat(intake.process(eventId)).isEqualTo(expected);
		assertThat(claims.count()).isZero();
		assertThat(history.count()).isZero();
		assertThat(result(eventId)).isEqualTo(expected);
	}

	@ParameterizedTest
	@ValueSource(strings = {"2026-11-23T00:00:00+09:00", "2026-11-23T23:59:59.999999+09:00",
		"2026-11-24T00:00:00+09:00", "2026-11-24T07:59:59.999999+09:00", "2026-11-22T15:00:00Z"})
	void receivesCancellationsFromPreviousLocalMidnightUntilStart(String time) {
		long eventId = event(9001, "1", 7001, OffsetDateTime.parse(time), snapshot(7001, START), "CANCELLED", "WEATHER");
		assertThat(intake.process(eventId)).isEqualTo("RECEIVED");
		assertThat(claims.count()).isEqualTo(1);
		assertThat(history.count()).isEqualTo(1);
		assertThat(result(eventId)).isEqualTo("RECEIVED");
		assertThat(source.pendingIds()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"2026-11-22T23:59:59.999999+09:00", "2026-11-24T08:00:00+09:00",
		"2026-11-24T08:00:00.000001+09:00"})
	void excludesBeforePreviousLocalMidnightAndCancellationAtOrAfterStart(String time) {
		long eventId = event(9001, "1", 7001, OffsetDateTime.parse(time), snapshot(7001, START), "CANCELLED", "WEATHER");
		assertThat(intake.process(eventId)).isEqualTo("OUTSIDE_CANCELLATION_WINDOW");
		assertThat(claims.count()).isZero();
		assertThat(history.count()).isZero();
		assertThat(source.pendingIds()).isEmpty();
	}

	@Test
	void previousDayCancellationStillRequiresCoverageAtOccurrence() {
		tx(() -> {
			field(entities.find(type("contract.InsuranceContract"), contractId), "coverageFrom",
				utc(START.withHour(0)));
			return null;
		});
		long eventId = event(9001, "1", 7001, START.minusDays(1), snapshot(7001, START), "CANCELLED", "WEATHER");
		assertThat(intake.process(eventId)).isEqualTo("NO_COVERED_CONTRACT");
		assertThat(claims.count()).isZero();
	}

	@ParameterizedTest
	@CsvSource({"0,1,RECEIVED", "-1,0,NO_COVERED_CONTRACT", "1,100,NO_COVERED_CONTRACT", "-100,1,RECEIVED"})
	void coverageIncludesStartAndExcludesEnd(long fromMicros, long toMicros, String expected) {
		LocalDateTime occurred = utc(CANCELLED);
		tx(() -> {
			Object contract = entities.find(type("contract.InsuranceContract"), contractId);
			field(contract, "coverageFrom", occurred.plus(fromMicros, ChronoUnit.MICROS));
			field(contract, "coverageTo", occurred.plus(toMicros, ChronoUnit.MICROS));
			return null;
		});
		long eventId = event(9001, "1", 7001, CANCELLED, snapshot(7001, START), "CANCELLED", "WEATHER");
		assertThat(intake.process(eventId)).isEqualTo(expected);
	}

	@Test
	void expiredContractStillCoversLateReceivedCancellation() {
		when(clock.instant()).thenReturn(Instant.parse("2027-02-01T00:00:00Z"));
		tx(() -> {
			field(entities.find(type("contract.InsuranceContract"), contractId), "status", "EXPIRED");
			Object version = entities.find(type("product.ProductVersion"), versionId);
			field(ReflectionTestUtils.getField(version, "product"), "status", "INACTIVE");
			return null;
		});
		long eventId = event(9001, "1", 7001, CANCELLED, snapshot(7001, START), "CANCELLED", "WEATHER");
		assertThat(intake.process(eventId)).isEqualTo("RECEIVED");
	}

	@Test
	void cancelledContractDoesNotCreateClaim() {
		tx(() -> {
			field(entities.find(type("contract.InsuranceContract"), contractId), "status", "CANCELLED");
			return null;
		});
		long eventId = event(9001, "1", 7001, CANCELLED, snapshot(7001, START), "CANCELLED", "WEATHER");
		assertThat(intake.process(eventId)).isEqualTo("NO_COVERED_CONTRACT");
		assertThat(claims.count()).isZero();
	}

	@ParameterizedTest
	@CsvSource({"2026-11-24T07:00:00-08:00,RECEIVED", "2026-11-23T08:00:00Z,RECEIVED",
		"2026-11-23T07:59:59.999999Z,OUTSIDE_CANCELLATION_WINDOW"})
	void usesOriginalWorkLocationTimeZoneForExistingAgreements(String occurred, String expected) {
		OffsetDateTime start = OffsetDateTime.parse("2026-11-24T08:00:00-08:00");
		ObjectNode work = snapshot(7001, start).put("agreedTimeZone", "America/Los_Angeles");
		long eventId = event(9001, "1", 7001, OffsetDateTime.parse(occurred), work, "CANCELLED", "WEATHER");
		assertThat(intake.process(eventId)).isEqualTo(expected);
	}

	@ParameterizedTest
	@ValueSource(strings = {"2026-11-24T07:00:00+09:00", "2026-11-23T00:00:00+09:00"})
	void repeatedEventAndNewVersionKeepOriginalIntakeEvidenceAndFinalStatus(String time) {
		OffsetDateTime occurred = OffsetDateTime.parse(time);
		long first = event(9001, "1", 7001, occurred, snapshot(7001, START), "CANCELLED", "WEATHER");
		intake.process(first);
		assertThat(intake.process(first)).isEqualTo("ALREADY_PROCESSED");
		ClaimCase original = claims.findAll().getFirst();
		tx(() -> {
			field(claims.findById(original.getId()).orElseThrow(), "status", "PAID");
			return null;
		});
		long revised = event(9001, "2", 7001, occurred, snapshot(7001, START), "CANCELLED", "WEATHER");
		assertThat(intake.process(revised)).isEqualTo("ALREADY_RECEIVED");
		assertThat(claims.count()).isEqualTo(1);
		assertThat(history.count()).isEqualTo(1);
		ClaimCase stored = claims.findById(original.getId()).orElseThrow();
		assertThat(stored.getTriggerEventId()).isEqualTo(first);
		assertThat(stored.getStatus()).isEqualTo("PAID");
	}

	@Test
	void separateAssignmentsAndProductsCreateSeparateClaims() {
		tx(() -> {
			contract(owner.id(), product("SECOND"), LocalDateTime.of(2026, 11, 1, 0, 0),
				LocalDateTime.of(2026, 12, 1, 0, 0), "ACTIVE");
			return null;
		});
		intake.process(event(9001, "1", 7001, CANCELLED, snapshot(7001, START), "CANCELLED", "WEATHER"));
		intake.process(event(9002, "1", 7002, CANCELLED, snapshot(7002, START), "CANCELLED", "WEATHER"));
		assertThat(claims.count()).isEqualTo(4);
		assertThat(history.count()).isEqualTo(4);
	}

	@Test
	void revokedLinkIsExcludedButRenewedConsentForSameOwnerWorks() {
		tx(() -> {
			field(entities.find(type("platform.PlatformLink"), linkId), "revokedAt", LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
			entities.flush();
			return null;
		});
		long skipped = event(9001, "1", 7001, CANCELLED, snapshot(7001, START), "CANCELLED", "WEATHER");
		assertThat(intake.process(skipped)).isEqualTo("INACTIVE_LINK");
		tx(() -> { link(owner.id(), 77); return null; });
		long eventId = event(9002, "1", 7002, CANCELLED, snapshot(7002, START), "CANCELLED", "WEATHER");
		assertThat(intake.process(eventId)).isEqualTo("RECEIVED");
	}

	@Test
	void anotherMemberLinkCannotTakeOwnershipOfHistoricalEvents() {
		tx(() -> {
			field(entities.find(type("platform.PlatformLink"), linkId), "revokedAt", LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
			entities.flush();
			link(account("WORKER").id(), 77);
			return null;
		});
		long eventId = event(9001, "1", 7001, CANCELLED, snapshot(7001, START), "CANCELLED", "WEATHER");
		assertThat(intake.process(eventId)).isEqualTo("INACTIVE_LINK");
		assertThat(claims.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"workerId", "assignmentId", "agreedTimeZone", "agreedDailyWage",
		"agreedLatitude", "agreedLongitude", "latitudeOnly", "longitudeOnly", "coordinateText"})
	void invalidStoredSnapshotRemainsPending(String field) {
		ObjectNode work = snapshot(7001, START);
		switch (field) {
			case "workerId", "assignmentId" -> work.put(field, 999999);
			case "agreedTimeZone" -> work.put(field, "invalid-zone");
			case "agreedDailyWage" -> work.put(field, 0);
			case "agreedLatitude" -> work.put(field, 90.000001).put("agreedLongitude", 127);
			case "agreedLongitude" -> work.put("agreedLatitude", 37).put(field, -180.000001);
			case "latitudeOnly" -> work.put("agreedLatitude", 37);
			case "longitudeOnly" -> work.put("agreedLongitude", 127);
			case "coordinateText" -> work.put("agreedLatitude", "37.123456").put("agreedLongitude", 127);
			default -> throw new IllegalArgumentException(field);
		}
		long eventId = event(9001, "1", 7001, CANCELLED, work, "CANCELLED", "WEATHER");
		assertThatThrownBy(() -> intake.process(eventId)).isInstanceOf(RuntimeException.class);
		assertThat(result(eventId)).isNull();
		assertThat(source.pendingIds()).contains(eventId);
		assertThat(claims.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"2026-11-24T07:00:00+09:00", "2026-11-23T00:00:00+09:00"})
	void historyFailureRollsBackClaimAndProcessingProgressThenRetries(String time) {
		long eventId = event(9001, "1", 7001, OffsetDateTime.parse(time), snapshot(7001, START), "CANCELLED", "WEATHER");
		doThrow(new IllegalStateException("temporary storage failure")).when(history).saveAndFlush(any());
		scheduler.run();
		assertThat(claims.count()).isZero();
		assertThat(history.count()).isZero();
		assertThat(result(eventId)).isEqualTo("RETRY_PENDING");
		assertThat(source.pendingIds()).isEmpty();
		reset(history);
		when(clock.instant()).thenReturn(NOW.plusSeconds(61));
		scheduler.run();
		assertThat(claims.count()).isEqualTo(1);
		assertThat(history.count()).isEqualTo(1);
		assertThat(result(eventId)).isEqualTo("RECEIVED");
	}

	@Test
	void migrationRequeuesOldTimeExclusionsAndPreservesCursorAndPaidClaim() {
		long previousDay = event(9001, "1", 7001, START.minusDays(1), snapshot(7001, START), "CANCELLED", "WEATHER");
		long tooEarly = event(9002, "1", 7002, START.minusDays(2), snapshot(7002, START), "CANCELLED", "WEATHER");
		long alreadyReceived = event(9003, "1", 7003, CANCELLED, snapshot(7003, START), "CANCELLED", "WEATHER");
		long nonWeather = event(9004, "1", 7004, CANCELLED, snapshot(7004, START), "CANCELLED", "FARM_CIRCUMSTANCES");
		intake.process(alreadyReceived);
		intake.process(nonWeather);
		long paidClaimId = claims.findAll().getFirst().getId();
		tx(() -> {
			for (long eventId : List.of(previousDay, tooEarly)) {
				Object stored = entities.find(type("platform.PlatformWorkEvent"), eventId);
				field(stored, "intakeResult", "NOT_SAME_DAY_BEFORE_START");
				field(stored, "intakeProcessedAt", LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
			}
			field(claims.findById(paidClaimId).orElseThrow(), "status", "PAID");
			Object cursor = entity("platform.PlatformWorkCursor");
			field(cursor, "workerId", 77L);
			field(cursor, "cursor", "saved-cursor");
			field(cursor, "updatedAt", LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
			entities.persist(cursor);
			return null;
		});

		// V5 당시의 제외 기록을 재현하고, 배포할 V6 SQL 자체를 실제 MySQL에서 검증한다.
		var migration = new ResourceDatabasePopulator(new ClassPathResource(
			"db/migration/V6__requeue_events_excluded_by_same_day_rule.sql"));
		migration.execute(dataSource);
		assertThat(source.pendingIds()).containsExactly(previousDay, tooEarly);
		assertThat(result(previousDay)).isNull();
		assertThat(result(tooEarly)).isNull();
		assertThat(result(alreadyReceived)).isEqualTo("RECEIVED");
		assertThat(result(nonWeather)).isEqualTo("NON_WEATHER_REASON");

		scheduler.run();
		assertThat(result(previousDay)).isEqualTo("RECEIVED");
		assertThat(result(tooEarly)).isEqualTo("OUTSIDE_CANCELLATION_WINDOW");
		assertThat(claims.count()).isEqualTo(2);
		assertThat(history.count()).isEqualTo(2);
		assertThat(claims.findById(paidClaimId).orElseThrow().getStatus()).isEqualTo("PAID");
		assertThat(tx(() -> entities.createQuery("select c.cursor from PlatformWorkCursor c where c.workerId = 77", String.class)
			.getSingleResult())).isEqualTo("saved-cursor");
		migration.execute(dataSource);
		assertThat(source.pendingIds()).isEmpty();
	}

	@Test
	void legacyEventLoadsAndStoresMissingSnapshot() {
		farm.server().expect(requestTo("http://farm.test/api/internal/insurance/workers/77/work-assignments/7001"))
			.andRespond(withSuccess(json.writeValueAsString(snapshot(7001, START)), MediaType.APPLICATION_JSON));
		long eventId = event(9001, "1", 7001, CANCELLED, null, "CANCELLED", "WEATHER");
		assertThat(intake.process(eventId)).isEqualTo("RECEIVED");
		String storedSnapshot = tx(() -> entities.createQuery(
			"select e.workSnapshot from PlatformWorkEvent e where e.id = :id", String.class)
			.setParameter("id", eventId).getSingleResult());
		assertThat(json.readTree(storedSnapshot).get("assignmentId").asLong()).isEqualTo(7001);
	}

	@Test
	void failedLegacyLookupDoesNotBlockOtherEventsAndRetriesAfterDelay() {
		String endpoint = "http://farm.test/api/internal/insurance/workers/77/work-assignments/7001";
		farm.server().expect(requestTo(endpoint)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
		farm.server().expect(requestTo(endpoint))
			.andRespond(withSuccess(json.writeValueAsString(snapshot(7001, START)), MediaType.APPLICATION_JSON));
		long retry = event(9001, "1", 7001, CANCELLED, null, "CANCELLED", "WEATHER");
		long valid = event(9002, "1", 7002, CANCELLED, snapshot(7002, START), "CANCELLED", "WEATHER");
		scheduler.run();
		assertThat(result(retry)).isEqualTo("RETRY_PENDING");
		assertThat(result(valid)).isEqualTo("RECEIVED");
		assertThat(claims.count()).isEqualTo(1);
		when(clock.instant()).thenReturn(NOW.plusSeconds(61));
		scheduler.run();
		assertThat(result(retry)).isEqualTo("RECEIVED");
		assertThat(claims.count()).isEqualTo(2);
	}

	@Test
	void existingManualClaimIsReused() {
		long eventId = event(9001, "1", 7001, CANCELLED, snapshot(7001, START), "CANCELLED", "WEATHER");
		long manualId = tx(() -> {
			ClaimCase manual = new ClaimCase(contractId, 7001, eventId,
				json.writeValueAsString(snapshot(7001, START)), LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
			field(manual, "openedVia", "MANUAL");
			return claims.saveAndFlush(manual).getId();
		});
		assertThat(intake.process(eventId)).isEqualTo("ALREADY_RECEIVED");
		assertThat(claims.count()).isEqualTo(1);
		assertThat(claims.findById(manualId).orElseThrow().getOpenedVia()).isEqualTo("MANUAL");
		assertThat(history.count()).isZero();
	}

	@Test
	void concurrentVersionsCreateOneClaimAndOneHistory() throws Exception {
		long first = event(9001, "1", 7001, CANCELLED, snapshot(7001, START), "CANCELLED", "WEATHER");
		long revised = event(9001, "2", 7001, CANCELLED, snapshot(7001, START), "CANCELLED", "WEATHER");
		CountDownLatch inside = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch secondAttempt = new CountDownLatch(1);
		AtomicInteger attempts = new AtomicInteger();
		PlatformClaimEvents sourceSpy = AopTestUtils.getUltimateTargetObject(source);
		var sourceAnswer = mockingDetails(sourceSpy).getMockCreationSettings().getDefaultAnswer();
		doAnswer(invocation -> {
			if (attempts.incrementAndGet() == 2) secondAttempt.countDown();
			return sourceAnswer.answer(invocation);
		}).when(sourceSpy).lockPending(anyLong());
		var realAnswer = mockingDetails(history).getMockCreationSettings().getDefaultAnswer();
		doAnswer(invocation -> {
			inside.countDown();
			assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
			return realAnswer.answer(invocation);
		}).when(history).saveAndFlush(any());
		try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
			try {
				Future<String> one = pool.submit(() -> intake.process(first));
				assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue();
				Future<String> two = pool.submit(() -> intake.process(revised));
				assertThat(secondAttempt.await(10, TimeUnit.SECONDS)).isTrue();
				assertThatThrownBy(() -> two.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
				verify(sourceSpy, times(1)).verifiedWork(any());
				release.countDown();
				assertThat(one.get(15, TimeUnit.SECONDS)).isEqualTo("RECEIVED");
				assertThat(two.get(15, TimeUnit.SECONDS)).isEqualTo("ALREADY_RECEIVED");
			} finally {
				release.countDown();
			}
		}
		assertThat(claims.count()).isEqualTo(1);
		assertThat(history.count()).isEqualTo(1);
	}

	@Test
	void ownListAndDetailReturnSnapshotsAndDenyOtherAccounts() throws Exception {
		intake.process(event(9001, "1", 7001, CANCELLED, snapshotWithCoordinates(7001, START), "CANCELLED", "WEATHER"));
		long claimId = claims.findAll().getFirst().getId();
		MockHttpSession session = login(owner);
		mvc.perform(get("/api/claims").session(session)).andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].status").value("REVIEWING"))
			.andExpect(jsonPath("$[0].productName").value("기상 보험 DEMO"));
		mvc.perform(get("/api/claims/{id}", claimId).session(session)).andExpect(status().isOk())
			.andExpect(jsonPath("$.claim.id").value(claimId)).andExpect(jsonPath("$.intakeSource.changeId").value(9001))
			.andExpect(jsonPath("$.work.assignmentId").value(7001)).andExpect(jsonPath("$.work.agreedDailyWage").value(120000))
			.andExpect(jsonPath("$.work.agreedTimeZone").value("GMT+9"))
			.andExpect(jsonPath("$.work.agreedLatitude").isNumber())
			.andExpect(jsonPath("$.work.agreedLatitude").value(37.123456))
			.andExpect(jsonPath("$.work.agreedLongitude").isNumber())
			.andExpect(jsonPath("$.work.agreedLongitude").value(127.654321));
		tx(() -> {
			field(entities.find(type("platform.PlatformLink"), linkId), "revokedAt", LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
			return null;
		});
		mvc.perform(get("/api/claims/{id}", claimId).session(session)).andExpect(status().isOk());
		Account other = tx(() -> account("WORKER"));
		MockHttpSession otherSession = login(other);
		mvc.perform(get("/api/claims").session(otherSession)).andExpect(status().isOk()).andExpect(content().json("[]"));
		mvc.perform(get("/api/claims/{id}", claimId).session(otherSession)).andExpect(status().isNotFound());
		mvc.perform(get("/api/claims")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/claims/{id}", claimId)).andExpect(status().isUnauthorized());
		MockHttpSession admin = login(tx(() -> account("ADMIN")));
		mvc.perform(get("/api/claims").session(admin)).andExpect(status().isForbidden());
		mvc.perform(post("/api/claims").session(session).with(csrf())).andExpect(status().isForbidden());
		for (String id : List.of("0", "-1", "abc", "9223372036854775808")) {
			mvc.perform(get("/api/claims/" + id).session(session)).andExpect(status().isBadRequest());
		}
	}

	private void expectPollingPage(String cursor, String nextCursor, long changeId, long assignmentId, ObjectNode work) {
		ObjectNode change = json.createObjectNode().put("changeId", changeId).put("sourceVersion", "1")
			.put("assignmentId", assignmentId).put("changeType", "CANCELLED").put("reasonCode", "WEATHER")
			.put("weatherReasonCode", "RAIN").put("reasonDetail", "기상 사유 취소")
			.put("effectiveAt", CANCELLED.toString()).put("recordedAt", CANCELLED.toString())
			.put("updatedAt", CANCELLED.toString());
		ObjectNode page = json.createObjectNode().put("workerId", 77).put("nextCursor", nextCursor).put("hasMore", false);
		page.putArray("items").add(change);
		String query = cursor == null ? "?limit=100" : "?cursor=" + cursor + "&limit=100";
		farm.server().expect(requestTo("http://farm.test/api/internal/insurance/workers/77/work-changes" + query))
			.andRespond(withSuccess(json.writeValueAsString(page), MediaType.APPLICATION_JSON));
		farm.server().expect(requestTo("http://farm.test/api/internal/insurance/workers/77/work-assignments/" + assignmentId))
			.andRespond(withSuccess(json.writeValueAsString(work), MediaType.APPLICATION_JSON));
	}

	private String storedCursor() {
		return tx(() -> entities.createQuery("select c.cursor from PlatformWorkCursor c where c.workerId = 77", String.class)
			.getSingleResult());
	}

	private ObjectNode snapshotWithCoordinates(long assignmentId, OffsetDateTime start) {
		return snapshot(assignmentId, start)
			.put("agreedLatitude", new BigDecimal("37.123456")).put("agreedLongitude", new BigDecimal("127.654321"));
	}

	@Test void manualBatchImportsThenCreatesClaimVisibleToWorkerAndAdmin() throws Exception {
		Account admin=tx(()->account("ADMIN"));
		expectPollingPage(null,"manual-complete",9001,7001,snapshotWithCoordinates(7001,START));
		mvc.perform(post("/api/admin/claims/intake-batches").session(login(admin)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"date\":\"2026-11-24\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.state").value("COMPLETED"))
			.andExpect(jsonPath("$.outcomes.RECEIVED").value(1)).andExpect(jsonPath("$.collection.savedEvents").value(1));
		assertThat(claims.count()).isEqualTo(1);assertThat(history.count()).isEqualTo(1);
		mvc.perform(get("/api/claims").session(login(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
		mvc.perform(get("/api/admin/claims").session(login(admin))).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
	}
	@Test void selectedDayAnd18CutoffLeaveOtherEventsPendingAndRepeatedIntakeIsSafe() {
		var date=START.toLocalDate();var cutoff=date.atTime(9,0); // UTC = 18:00 KST
		long matching=event(9001,"1",7001,CANCELLED,snapshotWithCoordinates(7001,START),"CANCELLED","WEATHER");
		long otherDay=event(9002,"1",7002,CANCELLED,snapshotWithCoordinates(7002,START.plusDays(1)),"CANCELLED","WEATHER");
		long tooLate=event(9003,"1",7003,START.withHour(19),snapshotWithCoordinates(7003,START),"CANCELLED","WEATHER");
		long revisedLater=event(9004,"1",7004,CANCELLED,snapshotWithCoordinates(7004,START),"CANCELLED","WEATHER");
		tx(()->{entities.createNativeQuery("update platform_work_event set source_updated_at='2026-11-24 09:00:00.000001' where id="+revisedLater).executeUpdate();return null;});
		assertThat(source.pendingIdsForDate(date,cutoff,0)).containsExactly(matching);
		assertThat(intake.processForDate(otherDay,date,cutoff)).isEqualTo("OUTSIDE_SELECTED_WORK_DATE");
		assertThat(intake.processForDate(tooLate,date,cutoff)).isEqualTo("OUTSIDE_BATCH_CUTOFF");
		assertThat(intake.processForDate(revisedLater,date,cutoff)).isEqualTo("OUTSIDE_BATCH_CUTOFF");
		assertThat(intake.processForDate(matching,date,cutoff)).isEqualTo("RECEIVED");
		assertThat(intake.processForDate(matching,date,cutoff)).isEqualTo("ALREADY_PROCESSED");
		assertThat(result(otherDay)).isNull();assertThat(result(tooLate)).isNull();assertThat(result(revisedLater)).isNull();
		assertThat(claims.count()).isEqualTo(1);assertThat(history.count()).isEqualTo(1);
	}
	@Test void intakeBatchRequiresAdminAndCsrfAndRejectsFutureCutoff() throws Exception {
		String endpoint="/api/admin/claims/intake-batches";
		mvc.perform(post(endpoint).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-11-24\"}")).andExpect(status().isUnauthorized());
		mvc.perform(post(endpoint).session(login(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-11-24\"}")).andExpect(status().isForbidden());
		var admin=login(tx(()->account("ADMIN")));
		mvc.perform(post(endpoint).session(admin).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-11-24\"}")).andExpect(status().isForbidden());
		mvc.perform(post(endpoint).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-11-26\"}")).andExpect(status().isBadRequest());
	}
	@Test void manualReviewRetryWaitRemainsPartialUntilDueThenCompletes() throws Exception {
		doReturn(new com.wonday.insurance.platform.ManualWorkChangeCollection.Result(0,0,0,0,List.of(),List.of())).when(manualCollection).collect();
		long retry=event(9001,"1",7001,CANCELLED,snapshotWithCoordinates(7001,START),"CANCELLED","WEATHER");
		var admin=login(tx(()->account("ADMIN")));
		doThrow(new IllegalStateException("temporary history failure")).when(history).saveAndFlush(any());
		mvc.perform(post("/api/admin/claims/intake-batches").session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-11-24\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PARTIAL")).andExpect(jsonPath("$.failedEventIds[0]").value(retry));
		assertThat(result(retry)).isEqualTo("RETRY_PENDING");assertThat(claims.count()).isZero();assertThat(history.count()).isZero();
		reset(history);when(clock.instant()).thenReturn(NOW.plusSeconds(30));
		assertThat(source.pendingIdsForDate(START.toLocalDate(),START.toLocalDate().atTime(9,0),0)).isEmpty();
		mvc.perform(post("/api/admin/claims/intake-batches").session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-11-24\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PARTIAL"))
			.andExpect(jsonPath("$.hasMoreEvents").value(true)).andExpect(jsonPath("$.failedEventIds.length()").value(0))
			.andExpect(jsonPath("$.remainingEvents").value(1)).andExpect(jsonPath("$.retryWaitingEvents").value(1))
			.andExpect(jsonPath("$.nextRetryAt").value("2026-11-25T09:01:00+09:00"));
		assertThat(claims.count()).isZero();assertThat(result(retry)).isEqualTo("RETRY_PENDING");
		when(clock.instant()).thenReturn(NOW.plusSeconds(61));
		mvc.perform(post("/api/admin/claims/intake-batches").session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-11-24\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.state").value("COMPLETED"))
			.andExpect(jsonPath("$.hasMoreEvents").value(false)).andExpect(jsonPath("$.remainingEvents").value(0))
			.andExpect(jsonPath("$.retryWaitingEvents").value(0)).andExpect(jsonPath("$.nextRetryAt").isEmpty());
		assertThat(result(retry)).isEqualTo("RECEIVED");assertThat(claims.count()).isEqualTo(1);assertThat(history.count()).isEqualTo(1);
	}
	@ParameterizedTest
	@CsvSource({"EARLY_ENDED,WEATHER,NOT_CANCELLED,404","EARLY_ENDED,WEATHER,NOT_CANCELLED,503",
		"CANCELLED,FARM_CIRCUMSTANCES,NON_WEATHER_REASON,404","CANCELLED,FARM_CIRCUMSTANCES,NON_WEATHER_REASON,503"})
	void manualReviewExcludedLegacyRecordsNeverFetchDetailsOrDefer(String type,String reason,String expected,int upstreamStatus) {
		doReturn(new com.wonday.insurance.platform.ManualWorkChangeCollection.Result(0,0,0,0,List.of(),List.of())).when(manualCollection).collect();
		long unknown=event(9001,"1",7001,CANCELLED,null,type,reason);
		long known=event(9002,"1",7002,CANCELLED,snapshot(7002,START),type,reason);
		long otherDay=event(9003,"1",7003,CANCELLED,snapshot(7003,START.plusDays(1)),type,reason);
		farm.server().expect(org.springframework.test.web.client.ExpectedCount.between(0,1),requestTo("http://farm.test/api/internal/insurance/workers/77/work-assignments/7001"))
			.andRespond(withStatus(HttpStatus.valueOf(upstreamStatus)));
		var admin=tx(()->account("ADMIN"));
		var response=manualBatch.run(admin.id(),START.toLocalDate());
		assertThat(response.state()).isEqualTo("COMPLETED");assertThat(response.failedEventIds()).isEmpty();
		assertThat(response.outcomes()).containsOnlyKeys(expected);assertThat(response.outcomes().get(expected)).isEqualTo(1);
		assertThat(result(known)).isEqualTo(expected);assertThat(result(unknown)).isNull();assertThat(result(otherDay)).isNull();
		assertThat(tx(()->entities.createQuery("select e.intakeNextAttemptAt from PlatformWorkEvent e where e.id=:id",LocalDateTime.class).setParameter("id",unknown).getSingleResult()))
			.isEqualTo(LocalDateTime.ofInstant(NOW,ZoneOffset.UTC));
		verify(source,never()).verifiedWork(any());verify(source,never()).defer(anyLong());
		// 날짜를 알 수 없는 비대상은 원래 자동 판정에서 상세 조회 없이 제외된다.
		scheduler.run();assertThat(result(unknown)).isEqualTo(expected);assertThat(result(otherDay)).isEqualTo(expected);
		verify(source,never()).verifiedWork(any());assertThat(claims.count()).isZero();assertThat(history.count()).isZero();
	}
	private long event(long changeId, String version, long assignmentId, OffsetDateTime occurred,
		ObjectNode snapshot, String type, String reason) {
		return tx(() -> {
			Object event = entity("platform.PlatformWorkEvent");
			field(event, "platformLinkId", linkId);
			field(event, "sourceChangeId", changeId);
			field(event, "sourceVersion", version);
			field(event, "assignmentId", assignmentId);
			field(event, "eventType", type);
			field(event, "reasonCode", reason);
			field(event, "reasonDetail", "작업 취소");
			field(event, "occurredAt", utc(occurred));
			field(event, "sourceUpdatedAt", utc(occurred));
			field(event, "receivedAt", LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
			field(event, "intakeNextAttemptAt", LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
			field(event, "workSnapshot", snapshot == null ? null : json.writeValueAsString(snapshot));
			entities.persist(event);
			entities.flush();
			return (Long) ReflectionTestUtils.getField(event, "id");
		});
	}

	private ObjectNode snapshot(long assignmentId, OffsetDateTime start) {
		ObjectNode work = json.createObjectNode();
		work.put("assignmentId", assignmentId).put("workerId", 77);
		work.put("confirmedAt", start.minusDays(3).toString());
		work.put("agreedWorkDate", start.toLocalDate().toString()).put("agreedTimeZone", "GMT+9");
		work.put("agreedWorkLocation", "시연 농장").put("agreedCropCode", "CABBAGE").put("agreedWorkTypeCode", "HARVEST");
		work.put("agreedStartAt", start.toString()).put("agreedEndAt", start.plusHours(9).toString());
		work.putNull("agreedBreakStartAt").putNull("agreedBreakEndAt");
		work.put("agreedDailyWage", 120000);
		return work;
	}

	private long product(String code) {
		Object product = entity("product.InsuranceProduct");
		field(product, "productCode", code);
		field(product, "name", "기상 보험 " + code);
		field(product, "description", "시연 상품");
		field(product, "status", "ACTIVE");
		entities.persist(product);
		Object version = entity("product.ProductVersion");
		field(version, "product", product);
		field(version, "versionNo", 1);
		field(version, "salesStartAt", LocalDateTime.of(2026, 1, 1, 0, 0));
		field(version, "termsText", "시연 약관");
		for (String field : List.of("premiumTerms", "stationSelectionRule", "windowRule", "indexRules", "payoutRules")) {
			field(version, field, "{}");
		}
		field(version, "eligibleWorkGroups", "[]");
		entities.persist(version);
		entities.flush();
		return (Long) ReflectionTestUtils.getField(version, "id");
	}

	private Account account(String role) {
		Object member = entity("member.Member");
		String loginId = UUID.randomUUID().toString();
		field(member, "loginId", loginId);
		field(member, "name", "시연 회원");
		field(member, "passwordHash", passwords.encode(PASSWORD));
		try {
			Object value = java.util.Arrays.stream(member.getClass().getDeclaredField("role").getType().getEnumConstants())
				.filter(item -> ((Enum<?>) item).name().equals(role)).findFirst().orElseThrow();
			field(member, "role", value);
		} catch (ReflectiveOperationException exception) {
			throw new IllegalStateException(exception);
		}
		entities.persist(member);
		entities.flush();
		return new Account((Long) ReflectionTestUtils.getField(member, "id"), loginId);
	}

	private long link(long memberId, long workerId) {
		Object link = entity("platform.PlatformLink");
		field(link, "memberId", memberId);
		field(link, "workerId", workerId);
		field(link, "consentVersion", "farm-platform-v1");
		field(link, "consentedAt", LocalDateTime.of(2026, 11, 1, 0, 0));
		entities.persist(link);
		entities.flush();
		return (Long) ReflectionTestUtils.getField(link, "id");
	}

	private long contract(long memberId, long versionId, LocalDateTime from, LocalDateTime to, String status) {
		Object contract = entity("contract.InsuranceContract");
		field(contract, "memberId", memberId);
		field(contract, "productVersionId", versionId);
		field(contract, "acceptedAt", from);
		field(contract, "coverageFrom", from);
		field(contract, "coverageTo", to);
		field(contract, "status", status);
		entities.persist(contract);
		entities.flush();
		return (Long) ReflectionTestUtils.getField(contract, "id");
	}

	private MockHttpSession login(Account account) throws Exception {
		return (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf())
			.contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(account.loginId(), PASSWORD)))
			.andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
	}

	private String result(long eventId) {
		return tx(() -> entities.createQuery("select e.intakeResult from PlatformWorkEvent e where e.id = :id", String.class)
			.setParameter("id", eventId).getSingleResult());
	}

	@Test void workerResponseNormalizesWorkTimesAndKeepsStoredUtcAndSnapshotUnchanged() throws Exception {
		ObjectNode work=snapshotWithCoordinates(7001,START);
		work.put("confirmedAt","2026-11-20T00:00:00.123456Z").put("agreedStartAt","2026-11-23T18:00:00-05:00")
			.put("agreedEndAt","2026-11-24T08:00:00Z").put("agreedBreakStartAt","2026-11-24T03:00:00Z")
			.put("agreedBreakEndAt","2026-11-24T03:30:00Z");
		intake.process(event(9001,"1",7001,CANCELLED,work,"CANCELLED","WEATHER"));
		var saved=claims.findAll().getFirst(); String original=saved.getWorkSnapshot();
		var session=login(owner);
		mvc.perform(get("/api/claims").session(session)).andExpect(status().isOk())
			.andExpect(jsonPath("$[0].openedAt").value("2026-11-25T09:00:00+09:00"));
		mvc.perform(get("/api/claims/"+saved.getId()).session(session)).andExpect(status().isOk())
			.andExpect(jsonPath("$.claim.updatedAt").value("2026-11-25T09:00:00+09:00"))
			.andExpect(jsonPath("$.intakeSource.occurredAt").value("2026-11-24T07:00:00+09:00"))
			.andExpect(jsonPath("$.work.confirmedAt").value("2026-11-20T09:00:00.123456+09:00"))
			.andExpect(jsonPath("$.work.agreedStartAt").value("2026-11-24T08:00:00+09:00"))
			.andExpect(jsonPath("$.work.agreedEndAt").value("2026-11-24T17:00:00+09:00"))
			.andExpect(jsonPath("$.work.agreedBreakStartAt").value("2026-11-24T12:00:00+09:00"))
			.andExpect(jsonPath("$.work.agreedBreakEndAt").value("2026-11-24T12:30:00+09:00"))
			.andExpect(jsonPath("$.work.agreedWorkDate").value("2026-11-24"));
		var after=claims.findById(saved.getId()).orElseThrow();
		assertThat(after.getWorkSnapshot()).isEqualTo(original);
		assertThat(after.getOpenedAt()).isEqualTo(LocalDateTime.ofInstant(NOW,ZoneOffset.UTC));
	}

	private static LocalDateTime utc(OffsetDateTime value) {
		return value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime().truncatedTo(ChronoUnit.MICROS);
	}

	private <T> T tx(Supplier<T> action) {
		return new TransactionTemplate(transactionManager).execute(status -> action.get());
	}

	private static Class<?> type(String name) {
		try {
			return Class.forName("com.wonday.insurance." + name);
		} catch (ClassNotFoundException exception) {
			throw new IllegalStateException(exception);
		}
	}

	private static Object entity(String name) {
		try {
			return BeanUtils.instantiateClass(type(name).getDeclaredConstructor());
		} catch (ReflectiveOperationException exception) {
			throw new IllegalStateException(exception);
		}
	}

	private static void field(Object object, String name, Object value) {
		ReflectionTestUtils.setField(object, name, value);
	}

	record Account(long id, String loginId) {}

	record FarmStub(RestClient client, MockRestServiceServer server) {}

	@TestConfiguration
	static class FarmTestConfiguration {
		@Bean
		FarmStub farmStub() {
			RestClient.Builder builder = RestClient.builder().baseUrl("http://farm.test");
			MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
			return new FarmStub(builder.build(), server);
		}

		@Bean
		@Primary
		RestClient claimTestFarmRestClient(FarmStub farm) {
			return farm.client();
		}
	}
}
