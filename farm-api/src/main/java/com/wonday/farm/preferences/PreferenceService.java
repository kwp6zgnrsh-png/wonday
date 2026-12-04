package com.wonday.farm.preferences;
import com.wonday.farm.member.*;
import com.wonday.farm.job.service.JobPostingSearch;
import com.wonday.farm.job.exception.WorkerJobPostingException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class PreferenceService {
 public record Input(int expectedVersion,List<String> regions,List<String> cropCodes,List<String> workGroupIds) {
  @Override public String toString(){return "PreferenceInput[redacted]";}
 }
 public record View(boolean registered,List<String> regions,List<String> cropCodes,List<String> workGroupIds,int version,OffsetDateTime updatedAt){}
 private final MemberRepository members;private final WorkerPreferencesRepository preferences;private final Clock clock;
 public PreferenceService(MemberRepository members,WorkerPreferencesRepository preferences,@Qualifier("jobClock")Clock clock){this.members=members;this.preferences=preferences;this.clock=clock;}
 @Transactional(readOnly=true) public View get(long member){worker(member,false);return preferences.findById(member).map(this::view).orElseGet(()->new View(false,List.of(),List.of(),List.of(),0,null));}
 @Transactional public View put(long member,Input input){
  if(input==null||input.expectedVersion()<0||input.regions()==null||input.cropCodes()==null||input.workGroupIds()==null)throw PreferenceException.invalid();
  final JobPostingSearch normalized;
  try{normalized=JobPostingSearch.parse(input.regions(),input.cropCodes(),input.workGroupIds(),null,null,null,null);}
  catch(WorkerJobPostingException e){throw new PreferenceException(HttpStatus.BAD_REQUEST,"INVALID_PREFERENCES",e.getMessage());}
  var regions=normalized.regions().stream().sorted().toList();var crops=normalized.cropCodes().stream().sorted().toList();var groups=normalized.workGroupIds().stream().sorted().toList();
  worker(member,true);var stored=preferences.findById(member);
  if(stored.isPresent()){
   var row=stored.get();boolean same=row.regions().equals(regions)&&row.crops().equals(crops)&&row.groups().equals(groups);
   if(same&&(row.version()==input.expectedVersion()||(long)row.version()==(long)input.expectedVersion()+1))return view(row);
   if(row.version()!=input.expectedVersion())throw conflict("PREFERENCES_VERSION_CONFLICT");
  }else if(input.expectedVersion()!=0)throw conflict("PREFERENCES_VERSION_CONFLICT");
  if(input.expectedVersion()==Integer.MAX_VALUE)throw conflict("PREFERENCES_VERSION_EXHAUSTED");
  var row=stored.orElseGet(()->new WorkerPreferences(member));
  row.replace(regions,crops,groups,LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS));
  return view(preferences.saveAndFlush(row));
 }
 private void worker(long member,boolean lock){
  if(member<=0)throw denied();var person=(lock?members.findByIdForPreferencesUpdate(member):members.findById(member)).orElseThrow(PreferenceService::denied);
  if(person.memberRole().orElse(null)!=MemberRole.WORKER)throw denied();
 }
 private View view(WorkerPreferences row){return new View(true,row.regions(),row.crops(),row.groups(),row.version(),row.updatedAt().atOffset(ZoneOffset.UTC));}
 private static PreferenceException denied(){return new PreferenceException(HttpStatus.FORBIDDEN,"WORKER_ROLE_REQUIRED","근로자 본인의 관심 조건만 조회·저장할 수 있습니다.");}
 private static PreferenceException conflict(String code){return new PreferenceException(HttpStatus.CONFLICT,code,"관심 조건이 변경됐습니다. 최신 조건과 작성 내용을 비교해 주세요.");}
}
