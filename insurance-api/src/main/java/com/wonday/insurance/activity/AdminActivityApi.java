package com.wonday.insurance.activity;

import com.wonday.insurance.member.MemberPrincipal;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/activity-logs")
public class AdminActivityApi {
    private final AdminActivityService activities;
    private final ActivityMonitorService monitor;
    public AdminActivityApi(AdminActivityService activities,ActivityMonitorService monitor) { this.activities = activities;this.monitor=monitor; }

    @GetMapping("/monitor")
    public ResponseEntity<ActivityMonitorService.Page> monitor(@AuthenticationPrincipal MemberPrincipal admin,
            @RequestParam java.time.LocalDate date, @RequestParam(defaultValue="ALL") String level,
            @RequestParam(defaultValue="ALL") String service, @RequestParam(defaultValue="") String q,
            @RequestParam(required=false) Integer hour,@RequestParam(required=false) String cursor,
            @RequestParam(defaultValue="50") int limit) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(monitor.list(admin.memberId(),date,level,service,q,hour,cursor,limit));
    }

    @GetMapping
    public ResponseEntity<AdminActivityService.Page> list(@AuthenticationPrincipal MemberPrincipal admin,
            @RequestParam(defaultValue="ALL") String scope, @RequestParam(required=false) Long targetId,
            @RequestParam(required=false) Long actorId, @RequestParam(required=false) String fromDate,
            @RequestParam(required=false) String toDate, @RequestParam(required=false) String cursor,
            @RequestParam(defaultValue="20") int limit) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
            activities.list(admin.memberId(), scope, targetId, actorId, fromDate, toDate, cursor, limit));
    }
}
