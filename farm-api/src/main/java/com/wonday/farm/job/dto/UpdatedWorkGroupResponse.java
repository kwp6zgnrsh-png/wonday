package com.wonday.farm.job.dto;

import java.util.List;
public record UpdatedWorkGroupResponse(long jobPostingId, String workGroupId, boolean changed,
    List<Schedule> schedules) {
    public record Schedule(long workScheduleId, int termsVersion, boolean changed) {}
}
