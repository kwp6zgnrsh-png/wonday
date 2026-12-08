package com.wonday.farm.work.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.wonday.farm.resume.WorkerResume;
import com.wonday.farm.resume.WorkerResumeRepository;
import com.wonday.farm.work.dto.WorkApplicantResponses;
import com.wonday.farm.work.exception.WorkApplicantException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class WorkApplicantResumeServiceTest {
    final WorkApplicantQueryService applicants = mock(WorkApplicantQueryService.class);
    final WorkerResumeRepository resumes = mock(WorkerResumeRepository.class);
    final WorkApplicantResumeService service = new WorkApplicantResumeService(applicants, resumes);
    WorkApplicantResponses.Detail allowed() {
        var detail = mock(WorkApplicantResponses.Detail.class);
        when(detail.workerId()).thenReturn(42L); when(detail.applicationId()).thenReturn(13L);
        when(detail.canViewContact()).thenReturn(true);
        when(applicants.detail(7, 2, 3, 13)).thenReturn(detail); return detail;
    }
    @Test void ownedCurrentApplicantReturnsLatestRegisteredResume() {
        allowed(); var row = new WorkerResume(42);
        var time = LocalDateTime.of(2026, 12, 8, 1, 2);
        row.replace("자기소개", "농작업 경력", "OWNED", time);
        when(resumes.findById(42L)).thenReturn(Optional.of(row));
        var result = service.get(7, 2, 3, 13);
        assertThat(result.applicationId()).isEqualTo(13); assertThat(result.workerId()).isEqualTo(42);
        assertThat(result.resume().registered()).isTrue(); assertThat(result.resume().summary()).isEqualTo("자기소개");
        assertThat(result.resume().experience()).isEqualTo("농작업 경력"); assertThat(result.resume().vehicleOwnership()).isEqualTo("OWNED");
        assertThat(result.resume().updatedAt()).isEqualTo(time.atOffset(ZoneOffset.UTC));
        verify(resumes, never()).saveAndFlush(any());
    }
    @Test void missingResumeIsExplicitlyUnregistered() {
        allowed(); when(resumes.findById(42L)).thenReturn(Optional.empty());
        var result = service.get(7, 2, 3, 13).resume();
        assertThat(result.registered()).isFalse(); assertThat(result.summary()).isEmpty();
        assertThat(result.version()).isZero(); assertThat(result.updatedAt()).isNull();
    }
    @Test void anotherEmployersPostingNeverReadsResume() {
        when(applicants.detail(7, 2, 3, 13)).thenThrow(WorkApplicantException.posting());
        assertThatThrownBy(() -> service.get(7, 2, 3, 13)).isInstanceOf(WorkApplicantException.class);
        verifyNoInteractions(resumes);
    }
    @Test void wrongScheduleNeverReadsResume() {
        when(applicants.detail(7, 2, 3, 13)).thenThrow(WorkApplicantException.schedule());
        assertThatThrownBy(() -> service.get(7, 2, 3, 13)).isInstanceOf(WorkApplicantException.class);
        verifyNoInteractions(resumes);
    }
    @Test void nonCurrentApplicationNeverReadsResume() {
        when(applicants.detail(7, 2, 3, 13)).thenThrow(WorkApplicantException.application());
        assertThatThrownBy(() -> service.get(7, 2, 3, 13)).isInstanceOf(WorkApplicantException.class);
        verifyNoInteractions(resumes);
    }
    @Test void workerRoleNeverReadsResume() {
        when(applicants.detail(7, 2, 3, 13)).thenThrow(new AccessDeniedException("Employer role required"));
        assertThatThrownBy(() -> service.get(7, 2, 3, 13)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(resumes);
    }
    @Test void withdrawnOrRejectedApplicantCannotReadResume() {
        var detail = allowed(); when(detail.canViewContact()).thenReturn(false);
        assertThatThrownBy(() -> service.get(7, 2, 3, 13)).isInstanceOfSatisfying(WorkApplicantException.class,
            error -> assertThat(error.code()).isEqualTo("RESUME_ACCESS_DENIED"));
        verifyNoInteractions(resumes);
    }
}
