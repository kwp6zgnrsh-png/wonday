package com.wonday.insurance.member;

import com.wonday.insurance.platform.WorkerIdentity;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MemberEnrollmentIdentityTests {
    private final MemberRepository repository = mock(MemberRepository.class);
    private final IdentityCipher cipher = mock(IdentityCipher.class);
    private final MemberEnrollmentService service = new MemberEnrollmentService(repository, cipher);

    @Test void usesOnlyTheAuthenticatedMembersStoredIdentity() {
        Member member = mock(Member.class);
        when(repository.findById(7L)).thenReturn(Optional.of(member));
        when(member.getRole()).thenReturn(MemberRole.WORKER);
        when(member.getName()).thenReturn("테스트 근로자");
        when(member.getPhone()).thenReturn("01000000000");
        when(member.getNationalityType()).thenReturn(NationalityType.DOMESTIC);
        when(member.getIdentityType()).thenReturn(IdentityType.forNationality(NationalityType.DOMESTIC));
        when(member.getIdentityNumberCiphertext()).thenReturn("encrypted");
        when(cipher.decrypt(7L, member.getIdentityType(), "encrypted")).thenReturn("9001011234567");
        WorkerIdentity result = service.readEnrollmentIdentity(7L);
        assertEquals("테스트 근로자", result.name());
        assertEquals("9001011234567", result.identityNumber());
        verify(repository).findById(7L);
    }

    @Test void rejectsMissingSavedIdentity() {
        Member member = mock(Member.class);
        when(repository.findById(7L)).thenReturn(Optional.of(member));
        when(member.getRole()).thenReturn(MemberRole.WORKER);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> service.readEnrollmentIdentity(7L)).getStatusCode().value());
        verifyNoInteractions(cipher);
    }

    @Test void rejectsNonWorker() {
        Member member = mock(Member.class);
        when(repository.findById(7L)).thenReturn(Optional.of(member));
        when(member.getRole()).thenReturn(MemberRole.ADMIN);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> service.readEnrollmentIdentity(7L)).getStatusCode().value());
        verifyNoInteractions(cipher);
    }
}
