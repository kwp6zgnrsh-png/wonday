package com.wonday.insurance.claim;

import com.wonday.insurance.member.MemberPrincipal;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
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
    @Transactional
    ResponseEntity<Document> upload(@AuthenticationPrincipal MemberPrincipal member, @PathVariable long claimId,
                @RequestParam("file") MultipartFile file, @RequestHeader("Idempotency-Key") UUID requestId) throws IOException {
        // Serialize uploads for a claim so the document limit cannot be bypassed concurrently.
        requireOwner(member.memberId(), claimId);
        claims.lockById(claimId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (file.isEmpty() || file.getSize() > 1024 * 1024)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File must be between 1 byte and 1 MB");
        byte[] bytes = file.getBytes();
        String type = bytes.length >= 5 && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F' && bytes[4] == '-' ? "application/pdf"
            : bytes.length >= 3 && (bytes[0] & 255) == 255 && (bytes[1] & 255) == 216 && (bytes[2] & 255) == 255 ? "image/jpeg"
            : bytes.length >= 8 && bytes[0] == (byte)137 && bytes[1] == 80 && bytes[2] == 78 && bytes[3] == 71 && bytes[4] == 13 && bytes[5] == 10 && bytes[6] == 26 && bytes[7] == 10 ? "image/png" : null;
        if (type == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only PDF, JPEG and PNG are supported");
        String name = file.getOriginalFilename() == null ? "document" : file.getOriginalFilename().replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "");
        if (name.isBlank() || name.length() > 255) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid file name");
        String fingerprint;
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(name.getBytes(StandardCharsets.UTF_8)); digest.update((byte)0); digest.update(bytes);
            fingerprint = HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        var previous = jdbc.query("SELECT id, file_name, file_size, content_fingerprint FROM claim_document WHERE claim_case_id=? AND request_id=? FOR UPDATE",
            (row, index) -> new Stored(new Document(row.getLong(1), row.getString(2), row.getLong(3)), row.getString(4)), claimId, requestId.toString());
        if (!previous.isEmpty()) {
            if (!fingerprint.equals(previous.getFirst().fingerprint())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Request key reused for different file");
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(previous.getFirst().document());
        }
        // Locking reads use the latest committed rows under MySQL REPEATABLE READ, even if ownership lookup created an older snapshot.
        if (jdbc.queryForList("SELECT id FROM claim_document WHERE claim_case_id=? FOR UPDATE", Long.class, claimId).size() >= 20)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Document limit reached");
        jdbc.update("INSERT INTO claim_document (claim_case_id, file_name, content_type, file_size, file_content, request_id, content_fingerprint) VALUES (?, ?, ?, ?, ?, ?, ?)",
            claimId, name, type, file.getSize(), bytes, requestId.toString(), fingerprint);
        Long id = jdbc.queryForObject("SELECT id FROM claim_document WHERE claim_case_id=? AND request_id=?", Long.class, claimId, requestId.toString());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(new Document(id, name, file.getSize()));
    }

    record Document(long id, String name, long size) {}
    record Stored(Document document, String fingerprint) {}
}
