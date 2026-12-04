package com.wonday.farm.resume;

import com.wonday.farm.member.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import com.wonday.farm.job.serialization.StrictIntegerDeserializer;
import com.wonday.farm.resume.serialization.ResumeStringDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

@Service
public class ResumeService {
    public record Input(
        @JsonDeserialize(using=StrictIntegerDeserializer.class) Integer expectedVersion,
        @JsonDeserialize(using=ResumeStringDeserializer.class) String summary,
        @JsonDeserialize(using=ResumeStringDeserializer.class) String experience,
        @JsonDeserialize(using=ResumeStringDeserializer.class) String vehicleOwnership
    ) {}
    public record View(boolean registered,String summary,String experience,String vehicleOwnership,int version,OffsetDateTime updatedAt) {}
    private final MemberRepository members; private final WorkerResumeRepository resumes; private final Clock clock;
    public ResumeService(MemberRepository members,WorkerResumeRepository resumes,@Qualifier("jobClock") Clock clock){this.members=members;this.resumes=resumes;this.clock=clock;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public View get(long memberId){worker(memberId,false);return resumes.findById(memberId).map(this::view).orElseGet(()->new View(false,"","",null,0,null));}
    @Transactional
    public View put(long memberId,Input input){
        validate(input);worker(memberId,true);
        var current=resumes.findById(memberId);
        if(current.isPresent()){
            var row=current.get();
            boolean same=row.summary().equals(input.summary())&&row.experience().equals(input.experience())&&Objects.equals(row.vehicleOwnership(),input.vehicleOwnership());
            // Only a same-version no-op or the immediately preceding identical write can be replayed.
            if(same&&(row.version()==input.expectedVersion()||(long)row.version()==(long)input.expectedVersion()+1))return view(row);
            if(row.version()!=input.expectedVersion())throw conflict();
        }else if(input.expectedVersion()!=0)throw conflict();
        if(input.expectedVersion()==Integer.MAX_VALUE)throw new ResumeException(HttpStatus.CONFLICT,"RESUME_VERSION_EXHAUSTED","저장 버전을 더 갱신할 수 없습니다.");
        var row=current.orElseGet(()->new WorkerResume(memberId));
        row.replace(input.summary(),input.experience(),input.vehicleOwnership(),LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS));
        return view(resumes.saveAndFlush(row));
    }
    private void worker(long id,boolean lock){
        if(id<=0)throw forbidden();
        var member=(lock?members.findByIdForResumeUpdate(id):members.findById(id)).orElseThrow(ResumeService::forbidden);
        if(member.memberRole().orElse(null)!=MemberRole.WORKER)throw forbidden();
    }
    private View view(WorkerResume row){return new View(true,row.summary(),row.experience(),row.vehicleOwnership(),row.version(),row.updatedAt().atOffset(ZoneOffset.UTC));}
    private void validate(Input i){
        if(i==null||i.expectedVersion()==null||i.expectedVersion()<0||i.summary()==null||i.experience()==null||i.summary().length()>800||i.experience().length()>800||
          i.vehicleOwnership()!=null&&!i.vehicleOwnership().equals("OWNED")&&!i.vehicleOwnership().equals("NOT_OWNED"))
            throw new ResumeException(HttpStatus.BAD_REQUEST,"INVALID_RESUME","자기소개·농작업 경험은 각각 800자 이내이며 차량 여부는 보유·미보유·미입력으로 입력해 주세요.");
    }
    private static ResumeException forbidden(){return new ResumeException(HttpStatus.FORBIDDEN,"WORKER_ROLE_REQUIRED","근로자 본인 이력서만 관리할 수 있습니다.");}
    private static ResumeException conflict(){return new ResumeException(HttpStatus.CONFLICT,"RESUME_VERSION_CONFLICT","이력서가 변경됐습니다. 최신 기록과 작성 내용을 비교해 주세요.");}
}
