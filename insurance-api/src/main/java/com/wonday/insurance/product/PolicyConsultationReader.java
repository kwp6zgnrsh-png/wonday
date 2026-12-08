package com.wonday.insurance.product;

import com.wonday.insurance.claim.ClaimConsultationReader;
import com.wonday.insurance.member.MemberAccessService;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

/** Resolves the version on the server. Never accepts a model-selected version for a personal claim. */
@Service
@Transactional(readOnly = true)
public class PolicyConsultationReader {
    private final JdbcTemplate jdbc;
    private final MemberAccessService members;
    private final ClaimConsultationReader claims;
    private final ProductQueryService products;
    public PolicyConsultationReader(JdbcTemplate jdbc, MemberAccessService members, ClaimConsultationReader claims, ProductQueryService products) {
        this.jdbc=jdbc; this.members=members; this.claims=claims; this.products=products;
    }
    public record Product(long productId, long productVersionId, String productName, int versionNo) {}
    public record Document(long productVersionId, String productName, int versionNo, String text) {
        @Override public String toString() { return "Document[REDACTED]"; }
    }
    public List<Product> catalog(long memberId) {
        members.requireWorker(memberId);
        return products.list().stream().limit(10)
            .map(p -> new Product(p.id(), p.productVersionId(), p.name(), p.versionNo())).toList();
    }
    public Document resolve(long memberId, Long claimId, Long productId) {
        members.requireWorker(memberId);
        if (claimId != null) {
            var claim = claims.progress(memberId, claimId).claim(); // checks both event and contract ownership
            return jdbc.query("""
                select v.id, p.name, v.version_no, v.terms_text
                from insurance_contract c join product_version v on v.id=c.product_version_id
                join insurance_product p on p.id=v.product_id where c.id=? and c.member_id=?
                """, (rs,n) -> new Document(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getString(4)),
                claim.contractId(), memberId).stream().findFirst().orElseThrow(PolicyConsultationReader::missing);
        }
        var available = catalog(memberId);
        var selected = available.stream().filter(p -> productId == null || p.productId()==productId).toList();
        if (selected.size()!=1) return null; // caller returns catalog, never silently mixes product versions
        long versionId=selected.getFirst().productVersionId();
        return jdbc.query("select v.id,p.name,v.version_no,v.terms_text from product_version v join insurance_product p on p.id=v.product_id where v.id=?",
            (rs,n) -> new Document(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getString(4)), versionId)
            .stream().findFirst().orElseThrow(PolicyConsultationReader::missing);
    }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"); }
}
