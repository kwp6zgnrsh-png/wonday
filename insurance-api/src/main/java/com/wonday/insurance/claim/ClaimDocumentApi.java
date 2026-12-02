package com.wonday.insurance.claim;

import com.wonday.insurance.member.MemberPrincipal;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/claims/{claimId}/documents")
@RequiredArgsConstructor
class ClaimDocumentApi {
    private final ClaimRepository claims;
    private final JdbcTemplate jdbc;

    private void requireOwner(long memberId, long claimId) {
        if (claims.findOwned(memberId, claimId).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @GetMapping
    ResponseEntity<List<Document>> list(@AuthenticationPrincipal MemberPrincipal member, @PathVariable long claimId) {
        requireOwner(member.memberId(), claimId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(jdbc.query(
            "SELECT id, file_name, file_size FROM claim_document WHERE claim_case_id = ? ORDER BY id DESC",
            (row, index) -> new Document(row.getLong("id"), row.getString("file_name"), row.getLong("file_size")), claimId));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void upload(@AuthenticationPrincipal MemberPrincipal member, @PathVariable long claimId,
                @RequestParam("file") MultipartFile file) throws IOException {
        // Serialize uploads for a claim so the document limit cannot be bypassed concurrently.
        requireOwner(member.memberId(), claimId);
        claims.lockById(claimId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (file.isEmpty() || file.getSize() > 1024 * 1024)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File must be between 1 byte and 1 MB");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM claim_document WHERE claim_case_id = ?", Long.class, claimId) >= 20)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Document limit reached");
        byte[] bytes = file.getBytes();
        String type = bytes.length >= 5 && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F' && bytes[4] == '-' ? "application/pdf"
            : bytes.length >= 3 && (bytes[0] & 255) == 255 && (bytes[1] & 255) == 216 && (bytes[2] & 255) == 255 ? "image/jpeg"
            : bytes.length >= 8 && bytes[0] == (byte)137 && bytes[1] == 80 && bytes[2] == 78 && bytes[3] == 71 && bytes[4] == 13 && bytes[5] == 10 && bytes[6] == 26 && bytes[7] == 10 ? "image/png" : null;
        if (type == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only PDF, JPEG and PNG are supported");
        String name = file.getOriginalFilename() == null ? "document" : file.getOriginalFilename().replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "");
        if (name.isBlank() || name.length() > 255) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid file name");
        jdbc.update("INSERT INTO claim_document (claim_case_id, file_name, content_type, file_size, file_content) VALUES (?, ?, ?, ?, ?)",
            claimId, name, type, file.getSize(), bytes);
    }

    record Document(long id, String name, long size) {}
}
