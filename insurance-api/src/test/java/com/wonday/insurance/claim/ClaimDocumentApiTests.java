package com.wonday.insurance.claim;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.AdditionalMatchers.aryEq;

import com.wonday.insurance.member.MemberPrincipal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class ClaimDocumentApiTests {
    ClaimRepository claims = mock(ClaimRepository.class);
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    MemberPrincipal member = mock(MemberPrincipal.class);
    ClaimDocumentApi api = new ClaimDocumentApi(claims, jdbc);

    @BeforeEach void prepare() {
        when(member.memberId()).thenReturn(7L);
        when(claims.findOwned(7, 10L)).thenReturn(List.of(mock(ClaimRepository.ClaimRow.class)));
        when(claims.lockById(10L)).thenReturn(Optional.of(mock(ClaimCase.class)));
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq(10L))).thenReturn(0L);
    }

    @Test void rejectsOtherMembersClaimWithoutWriting() {
        assertThatThrownBy(() -> api.upload(member, 11, pdf())).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(jdbc);
    }

    @Test void checksActualContentInsteadOfDeclaredMimeType() {
        var file = new MockMultipartFile("file", "evidence.pdf", "application/pdf", "not a PDF".getBytes());
        assertThatThrownBy(() -> api.upload(member, 10, file)).isInstanceOf(ResponseStatusException.class);
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void rejectsOversizedFiles() {
        var file = new MockMultipartFile("file", "evidence.pdf", "application/pdf", new byte[1024 * 1024 + 1]);
        assertThatThrownBy(() -> api.upload(member, 10, file)).isInstanceOf(ResponseStatusException.class);
    }

    @Test void persistsFileBytesForOwnedClaim() throws Exception {
        api.upload(member, 10, pdf());
        verify(jdbc).update(anyString(), eq(10L), eq("evidence.pdf"), eq("application/pdf"), eq(8L), aryEq("%PDF-1.7".getBytes()));
    }

    @Test void enforcesPerClaimDocumentLimit() {
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq(10L))).thenReturn(20L);
        assertThatThrownBy(() -> api.upload(member, 10, pdf())).isInstanceOf(ResponseStatusException.class);
    }

    private MockMultipartFile pdf() { return new MockMultipartFile("file", "evidence.pdf", "application/pdf", "%PDF-1.7".getBytes()); }
}
