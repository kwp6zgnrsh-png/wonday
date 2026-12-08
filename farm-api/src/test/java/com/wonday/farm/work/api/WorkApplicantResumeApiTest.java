package com.wonday.farm.work.api;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.resume.ResumeService;
import com.wonday.farm.work.exception.WorkApplicantException;
import com.wonday.farm.work.service.WorkApplicantResumeService;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class WorkApplicantResumeApiTest {
    final WorkApplicantResumeService service = mock(WorkApplicantResumeService.class);
    final WorkApplicantResumeApi api = new WorkApplicantResumeApi(service);
    FarmPrincipal principal(MemberRole role) { var p=mock(FarmPrincipal.class); when(p.role()).thenReturn(role); return p; }
    @Test void missingSessionIsDeniedWithoutQuery() {
        assertThatThrownBy(() -> api.get(null,"2","3","13")).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(service);
    }
    @Test void workerSessionIsDeniedWithoutQuery() {
        var p=principal(MemberRole.WORKER);
        assertThatThrownBy(() -> api.get(p,"2","3","13")).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(service);
    }
    @Test void invalidTargetIsDeniedWithoutQuery() {
        var p=principal(MemberRole.EMPLOYER);
        assertThatThrownBy(() -> api.get(p,"02","3","13")).isInstanceOf(WorkApplicantException.class);
        verifyNoInteractions(service);
    }
    @Test void responseIsNeverCached() {
        var p=principal(MemberRole.EMPLOYER); when(p.memberId()).thenReturn(7L);
        var result=new WorkApplicantResumeService.View(13,42,new ResumeService.View(false,"","",null,0,null));
        when(service.get(7,2,3,13)).thenReturn(result);
        var response=api.get(p,"2","3","13");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getBody()).isSameAs(result);
    }
}
