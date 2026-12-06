package com.wonday.insurance.activity;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OperatorFailureWriter {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    // Logging must survive a rolled-back operation, and must not change its response.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String action, String type, Long target, Integer status, Long duration, String path) {
        jdbc.update("""
            insert into operator_failure_log(occurred_at,action,level,target_type,target_id,http_status,duration_ms,request_id,path_template)
            values (?,?,?,?,?,?,?,?,?)
            """, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC), action,
            status != null && status < 500 ? "WARN" : "ERROR", type, target, status, duration, UUID.randomUUID().toString(), path);
    }

}
