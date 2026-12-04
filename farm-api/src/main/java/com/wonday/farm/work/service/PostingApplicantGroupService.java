package com.wonday.farm.work.service;
import com.wonday.farm.member.*;
import com.wonday.farm.work.repository.*;
import com.wonday.farm.work.validation.WorkApplicantCursor;
import com.wonday.farm.work.exception.WorkApplicantException;
import java.time.LocalDate;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class PostingApplicantGroupService {
 private static final Set<String> FILTERS=Set.of("ALL","PENDING","CONFIRMED","NOT_SELECTED","WITHDRAWN","CANCELLED","EARLY_ENDED","COMPLETED","UNKNOWN");
 private final MemberRepository members;private final WorkApplicantRepository ownership;private final PostingApplicantGroupRepository repository;
 public PostingApplicantGroupService(MemberRepository members,WorkApplicantRepository ownership,PostingApplicantGroupRepository repository){this.members=members;this.ownership=ownership;this.repository=repository;}
 public record DateItem(long applicationId,long workScheduleId,LocalDate workDate,int applicationRound,String status,String workStatus,String notSelectedReasonCode){}
 public record Person(long workerId,String name,String maskedPhone,String phoneState,List<DateItem> dates){}
 public record Page(long jobPostingId,List<Person> items,String nextCursor,boolean hasMore){}
 public Page list(long employer,long posting,String status,String limit,String cursor){
  if(employer<=0||posting<=0)throw WorkApplicantException.invalid();
  members.findById(employer).filter(m->m.memberRole().orElse(null)==MemberRole.EMPLOYER).orElseThrow(()->new AccessDeniedException("Employer role required"));
  ownership.findOwnedPosting(employer,posting).orElseThrow(WorkApplicantException::posting);
  String filter=status==null?"ALL":status;if(!FILTERS.contains(filter))throw WorkApplicantException.invalid();
  if(limit!=null&&!limit.matches("[0-9]{1,3}"))throw WorkApplicantException.invalid();int size=limit==null?20:Integer.parseInt(limit);if(size<1||size>100)throw WorkApplicantException.invalid();
  // 날짜별 커서와 구분한다. 페이지 위치이며 모든 쿼리에서 소유자를 검사한다.
  Long anchor=WorkApplicantCursor.decode(cursor,employer,posting,0,filter);
  var groups=repository.groups(employer,posting,filter,anchor==null?0:anchor,size+1);boolean more=groups.size()>size;var visible=groups.subList(0,Math.min(groups.size(),size));
  var rows=visible.isEmpty()?List.<PostingApplicantGroupRepository.Row>of():repository.rows(employer,posting,visible.stream().map(PostingApplicantGroupRepository.Group::getWorkerId).toList());
  Map<Long,List<PostingApplicantGroupRepository.Row>> byWorker=new LinkedHashMap<>();for(var row:rows)byWorker.computeIfAbsent(row.getWorkerId(),key->new ArrayList<>()).add(row);
  var people=visible.stream().map(group->{var dates=byWorker.get(group.getWorkerId());if(dates==null||dates.isEmpty())throw new IllegalStateException("Current applicant group missing");var first=dates.getFirst();return new Person(first.getWorkerId(),first.getName(),first.getMaskedPhone(),first.getPhoneState(),dates.stream().map(row->new DateItem(row.getApplicationId(),row.getWorkScheduleId(),row.getWorkDate(),row.getApplicationRound(),row.getStatus(),row.getWorkStatus(),row.getNotSelectedReasonCode())).toList());}).toList();
  String next=more?WorkApplicantCursor.encode(employer,posting,0,filter,visible.getLast().getAnchorId()):null;
  return new Page(posting,people,next,more);
 }
}
