package com.wonday.insurance.member;

import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
class MemberConsentDraftService {
    static final String VERSION = "farm-platform-v4-draft";
    static final Set<String> ACCEPTED_VERSIONS = Set.of("farm-platform-v3-draft", VERSION);
    static final Set<String> KEYS = Set.of("1-0", "2-0", "3-0", "4-0", "4-1", "5-0", "5-1");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    void validate(Draft draft, NationalityType nationality) {
        if (draft == null) return;
        if (draft.version() == null || !ACCEPTED_VERSIONS.contains(draft.version()) || !draft.enabled() || draft.items() == null || !KEYS.containsAll(draft.items().keySet()) || draft.items().values().stream().anyMatch(Objects::isNull)) throw invalid();
        var required = new ArrayList<>(List.of("1-0", "2-0", "3-0"));
        if (nationality == NationalityType.FOREIGN) required.addAll(List.of("4-0", "4-1"));
        if (required.stream().anyMatch(key -> !Boolean.TRUE.equals(draft.items().get(key)))) throw invalid();
    }
    void save(long memberId, Draft draft) {
        if (draft == null) return;
        if (draft.version() == null || !ACCEPTED_VERSIONS.contains(draft.version())) throw invalid();
        var choices = new TreeMap<String,Boolean>();
        KEYS.forEach(key -> choices.put(key, Boolean.TRUE.equals(draft.items().get(key))));
        jdbc.update("INSERT INTO member_consent_draft(member_id,draft_version,choices_json) VALUES (?,?,?)", memberId, draft.version(), json.writeValueAsString(choices));
    }
    Draft read(long memberId) {
        return jdbc.query("SELECT draft_version,choices_json FROM member_consent_draft WHERE member_id=?",
            (row,index) -> new Draft(row.getString(1), true, json.readValue(row.getString(2), new tools.jackson.core.type.TypeReference<Map<String,Boolean>>() {})), memberId).stream().findFirst().orElse(null);
    }
    static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Incomplete or unsupported consent draft"); }
    record Draft(String version, boolean enabled, Map<String,Boolean> items) {}
}
