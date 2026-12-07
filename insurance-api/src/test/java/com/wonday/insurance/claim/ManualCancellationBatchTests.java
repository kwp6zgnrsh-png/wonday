package com.wonday.insurance.claim;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.wonday.insurance.member.MemberAccessService;
import com.wonday.insurance.platform.*;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class ManualCancellationBatchTests {
    final MemberAccessService members=mock(MemberAccessService.class);
    final ManualWorkChangeCollection collection=mock(ManualWorkChangeCollection.class);
    final PlatformClaimEvents events=mock(PlatformClaimEvents.class);
    final ClaimIntakeService intake=mock(ClaimIntakeService.class);
    final Clock clock=Clock.fixed(Instant.parse("2026-11-25T09:00:00Z"),ZoneOffset.UTC);
    final ManualCancellationBatchService service=new ManualCancellationBatchService(members,collection,events,intake,clock);
    final LocalDate date=LocalDate.of(2026,11,24);
    final LocalDateTime cutoff=LocalDateTime.of(2026,11,24,9,0);
    @Test void runsSelectedWorkDateAt18AndReportsPerEventOutcomes() {
        when(collection.collect()).thenReturn(new ManualWorkChangeCollection.Result(1,1,1,2,List.of(),List.of()));
        when(events.pendingIdsForDate(date,cutoff,0)).thenReturn(List.of(1L,2L));
        when(intake.processForDateDetails(1,date,cutoff)).thenReturn(new ClaimIntakeService.Outcome("RECEIVED",List.of(71L,72L)));
        when(intake.processForDateDetails(2,date,cutoff)).thenReturn(new ClaimIntakeService.Outcome("NO_COVERED_CONTRACT",List.of()));
        when(events.remainingForDate(date,cutoff)).thenReturn(new PlatformClaimEvents.Remaining(0,0,null));
        var result=service.run(7,date);
        assertThat(result.asOf().toString()).isEqualTo("2026-11-24T18:00+09:00");
        assertThat(result.outcomes()).containsEntry("RECEIVED",1).containsEntry("NO_COVERED_CONTRACT",1);
        assertThat(result.newClaimIds()).containsExactly(71L,72L);
        assertThat(result.state()).isEqualTo("COMPLETED");verify(members).requireAdmin(7);
    }
    @Test void partialImportAndIntakeFailureAreNotReportedAsSuccess() {
        when(collection.collect()).thenReturn(new ManualWorkChangeCollection.Result(2,0,1,1,List.of(8L),List.of(new ManualWorkChangeCollection.Failure(9,"UPSTREAM"))));
        when(events.pendingIdsForDate(date,cutoff,0)).thenReturn(List.of(1L,2L));
        when(intake.processForDateDetails(1,date,cutoff)).thenThrow(new IllegalStateException("private detail"));
        when(intake.processForDateDetails(2,date,cutoff)).thenReturn(new ClaimIntakeService.Outcome("RECEIVED",List.of(71L,72L)));
        when(events.remainingForDate(date,cutoff)).thenReturn(new PlatformClaimEvents.Remaining(1,1,LocalDateTime.ofInstant(clock.instant().plusSeconds(60),ZoneOffset.UTC)));
        var result=service.run(7,date);
        assertThat(result.state()).isEqualTo("PARTIAL");assertThat(result.failedEventIds()).containsExactly(1L);
        assertThat(result.outcomes()).containsEntry("RECEIVED",1);verify(events).defer(1);
    }
    @Test void future18CutoffIsRejectedWithoutCallingFarmOrProcessingEvents() {
        assertThatThrownBy(()->service.run(7,LocalDate.of(2026,11,26))).isInstanceOf(PlatformVerificationException.class);
        verifyNoInteractions(collection,events,intake);
    }
    @Test void retryWaitingWithoutRunnableCandidatesStillReturnsPartialAndNextRetryTime() {
        when(collection.collect()).thenReturn(new ManualWorkChangeCollection.Result(0,0,0,0,List.of(),List.of()));
        when(events.pendingIdsForDate(date,cutoff,0)).thenReturn(List.of());
        when(events.remainingForDate(date,cutoff)).thenReturn(new PlatformClaimEvents.Remaining(1,1,LocalDateTime.ofInstant(clock.instant().plusSeconds(60),ZoneOffset.UTC)));
        var result=service.run(7,date);
        assertThat(result.state()).isEqualTo("PARTIAL");assertThat(result.hasMoreEvents()).isTrue();
        assertThat(result.failedEventIds()).isEmpty();assertThat(result.remainingEvents()).isEqualTo(1);
        assertThat(result.retryWaitingEvents()).isEqualTo(1);assertThat(result.nextRetryAt().toInstant()).isEqualTo(clock.instant().plusSeconds(60));
        verifyNoInteractions(intake);
    }
}
