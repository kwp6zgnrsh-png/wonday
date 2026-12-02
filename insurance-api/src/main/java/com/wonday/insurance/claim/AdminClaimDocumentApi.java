package com.wonday.insurance.claim;

import com.wonday.insurance.member.MemberPrincipal;
import com.wonday.insurance.member.MemberAccessService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/claims/{claimId}/documents")
@RequiredArgsConstructor
class AdminClaimDocumentApi {
    private final MemberAccessService access;
    private final ClaimRepository claims;
    private final JdbcTemplate jdbc;
    private void authorize(long memberId, long claimId) {
        access.requirePrivateAdmin(memberId);
        if (!claims.existsById(claimId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    @GetMapping
    ResponseEntity<List<ClaimDocumentApi.Document>> list(@AuthenticationPrincipal MemberPrincipal admin, @PathVariable long claimId) {
        authorize(admin.memberId(), claimId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(jdbc.query(
            "SELECT id,file_name,file_size FROM claim_document WHERE claim_case_id=? ORDER BY id DESC",
            (row,index) -> new ClaimDocumentApi.Document(row.getLong(1), row.getString(2), row.getLong(3)), claimId));
    }
    @GetMapping("/{documentId}")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal MemberPrincipal admin, @PathVariable long claimId, @PathVariable long documentId) {
        authorize(admin.memberId(), claimId);
        var rows = jdbc.query("SELECT file_name, content_type, file_content FROM claim_document WHERE claim_case_id=? AND id=?",
            (row,index) -> new Download(row.getString(1), row.getString(2), row.getBytes(3)), claimId, documentId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var file = rows.getFirst();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff")
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.name(), StandardCharsets.UTF_8).build().toString())
            .contentType(MediaType.parseMediaType(file.type())).body(file.bytes());
    }
    record Download(String name, String type, byte[] bytes) {}
}
