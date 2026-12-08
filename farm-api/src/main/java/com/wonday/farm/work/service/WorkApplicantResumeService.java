package com.wonday.farm.work.service;

import com.wonday.farm.resume.ResumeService;
import com.wonday.farm.resume.WorkerResumeRepository;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkApplicantResumeService {
    public record View(long applicationId, long workerId, ResumeService.View resume) {}
    private final WorkApplicantQueryService applicants;
    private final WorkerResumeRepository resumes;
    public WorkApplicantResumeService(WorkApplicantQueryService applicants, WorkerResumeRepository resumes) {
        this.applicants = applicants; this.resumes = resumes;
    }
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public View get(long employerId, long postingId, long scheduleId, long applicationId) {
        // 공고 소유자, 날짜 소속, 현재 지원 회차를 기존 상세 조회와 동일하게 검증한다.
        var applicant = applicants.detail(employerId, postingId, scheduleId, applicationId);
        if (!applicant.canViewContact()) throw com.wonday.farm.work.exception.WorkApplicantException.resume();
        var resume = resumes.findById(applicant.workerId()).map(row -> new ResumeService.View(
            true, row.summary(), row.experience(), row.vehicleOwnership(), row.version(), row.updatedAt().atOffset(ZoneOffset.UTC)))
            .orElseGet(() -> new ResumeService.View(false, "", "", null, 0, null));
        return new View(applicant.applicationId(), applicant.workerId(), resume);
    }
}
