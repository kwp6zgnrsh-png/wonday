package com.wonday.farm.favorite;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import com.wonday.farm.application.repository.ApplicationRequestLockRepository;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.*;
import com.wonday.farm.member.*;
import com.wonday.farm.reference.AgriculturalCodeCatalog;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
@Service
public class FavoriteService {
 private final MemberRepository members;private final FavoriteRepository favorites;
 private final FavoriteReceiptRepository receipts;private final ApplicationRequestLockRepository locks;
 private final JobPostingRepository postings;private final WorkScheduleRepository schedules;
 private final AgriculturalCodeCatalog codes;private final Clock clock;
 private final JsonMapper mapper=JsonMapper.builder().disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS).build();
 public FavoriteService(MemberRepository members,FavoriteRepository favorites,FavoriteReceiptRepository receipts,
  ApplicationRequestLockRepository locks,JobPostingRepository postings,WorkScheduleRepository schedules,
  AgriculturalCodeCatalog codes,@Qualifier("jobClock")Clock clock){
  this.members=members;this.favorites=favorites;this.receipts=receipts;this.locks=locks;
  this.postings=postings;this.schedules=schedules;this.codes=codes;this.clock=clock;
 }
 private void worker(long id){
  members.findById(id).filter(m->m.memberRole().orElse(null)==MemberRole.WORKER).orElseThrow(()->new AccessDeniedException("Worker required"));
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public FavoriteResponses.Count count(long workerId){worker(workerId);return new FavoriteResponses.Count(favorites.countByWorkerIdAndActiveTrue(workerId));}
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public FavoriteResponses.States states(long workerId,List<Long> ids){
  worker(workerId);if(ids==null||ids.isEmpty()||ids.size()>100||ids.stream().anyMatch(i->i==null||i<=0))throw FavoriteException.invalid();
  var distinct=ids.stream().distinct().toList();
  var available=new HashSet<Long>();postings.findAllById(distinct).forEach(p->available.add(p.getId()));
  var rows=new HashMap<Long,Favorite>();favorites.findByWorkerIdAndPosting_IdIn(workerId,distinct).forEach(f->rows.put(f.getPosting().getId(),f));
  return new FavoriteResponses.States(distinct.stream().map(id->state(id,available.contains(id),rows.get(id))).toList());
 }
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public FavoriteResponses.State change(long workerId,long postingId,boolean desired,long expectedVersion,String key){
  if(postingId<=0||expectedVersion<0||key==null||!key.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}"))throw FavoriteException.invalid();
  worker(workerId);key=key.toLowerCase(Locale.ROOT);
  String fingerprint=hash(postingId+"|"+desired+"|"+expectedVersion);
  locks.ensureExists(workerId);locks.lockWorker(workerId).orElseThrow(()->new IllegalStateException("Missing worker lock"));
  var saved=receipts.findByWorkerIdAndRequestKey(workerId,key);
  if(saved.isPresent()){
   if(!fingerprint.equals(saved.get().getFingerprint()))throw FavoriteException.conflict("IDEMPOTENCY_KEY_CONFLICT");
   var original=mapper.readValue(saved.get().getPayload(),FavoriteResponses.State.class);
   if(original.jobPostingId()!=postingId||original.favorite()!=desired||!original.available())throw new IllegalStateException("Invalid receipt");
   return original;
  }
  var posting=postings.findByIdForUpdate(postingId).orElseThrow(()->new FavoriteException(HttpStatus.NOT_FOUND,"JOB_POSTING_NOT_FOUND"));
  var row=favorites.findByWorkerIdAndPosting_Id(workerId,postingId).orElse(null);
  if((row==null?0:row.getVersion())!=expectedVersion)throw FavoriteException.conflict("FAVORITE_VERSION_CONFLICT");
  var now=LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS),ZoneOffset.UTC);
  if(row==null&&desired)row=favorites.saveAndFlush(new Favorite(workerId,posting,now));
  else if(row!=null){row.change(desired,now);favorites.saveAndFlush(row);}
  var result=state(postingId,true,row);
  receipts.saveAndFlush(new FavoriteReceipt(workerId,key,fingerprint,mapper.writeValueAsString(result)));
  return result;
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public FavoriteResponses.Page page(long workerId,int limit,String cursor){
  worker(workerId);if(limit<1||limit>50)throw FavoriteException.invalid();
  var anchor=decode(workerId,cursor);
  var rows=favorites.page(workerId,anchor==null?null:anchor.at(),anchor==null?null:anchor.id(),PageRequest.of(0,limit+1));
  boolean more=rows.size()>limit;var visible=rows.subList(0,Math.min(limit,rows.size()));
  if(visible.isEmpty())return new FavoriteResponses.Page(List.of(),null,false);
  var ids=visible.stream().map(f->f.getPosting().getId()).toList();
  var dates=schedules.findForWorkerPostings(ids);Instant now=clock.instant();
  var items=visible.stream().map(f->{
   var p=f.getPosting();var plans=dates.stream().filter(s->s.getJobPosting().getId().equals(p.getId())).toList();
   var all=plans.stream().map(WorkSchedule::getWorkDate).distinct().sorted().toList();
   var open=plans.stream().filter(s->recruiting(s,now)).map(WorkSchedule::getWorkDate).distinct().sorted().toList();
   return new FavoriteResponses.Item(state(p.getId(),true,f),new FavoriteResponses.Posting(p.getId(),p.getTitle(),p.getWorkLocation(),
    p.getCropCode(),codes.cropName(p.getCropCode()),p.getWorkTypeCode(),codes.workTypeName(p.getWorkTypeCode()),p.getWorkGroupId(),
    p.getHeadcount(),p.getDailyWage(),p.getLatitude(),p.getLongitude(),recruitmentStatus(plans,now,open),all,open));
  }).toList();
  var last=visible.getLast();
  String next=more?Base64.getUrlEncoder().withoutPadding().encodeToString((workerId+"|"+last.getFavoritedAt()+"|"+last.getId()).getBytes(StandardCharsets.UTF_8)):null;
  return new FavoriteResponses.Page(items,next,more);
 }
 private static String recruitmentStatus(List<WorkSchedule> plans,Instant now,List<LocalDate> open){
  if(!open.isEmpty())return "RECRUITING";if(plans.isEmpty())return "UNKNOWN";
  boolean paused=false;
  for(var s:plans)if(s.getStatus()==WorkSchedule.Status.OPEN||s.getStatus()==WorkSchedule.Status.PAUSED){
   try{var offsets=ZoneId.of(s.getJobPosting().getTimeZone()).getRules().getValidOffsets(s.getPlannedStartAt());
    if(offsets.size()!=1)return "UNKNOWN";if(now.isBefore(s.getPlannedStartAt().toInstant(offsets.getFirst())))paused=true;
   }catch(RuntimeException ex){return "UNKNOWN";}
  }
  return paused?"PAUSED":"ENDED";
 }
 private static boolean recruiting(WorkSchedule s,Instant now){
  if(s.getStatus()!=WorkSchedule.Status.OPEN)return false;
  try{var start=s.getPlannedStartAt();var offsets=ZoneId.of(s.getJobPosting().getTimeZone()).getRules().getValidOffsets(start);
   return offsets.size()==1&&now.isBefore(start.toInstant(offsets.getFirst()));
  }catch(RuntimeException e){return false;}
 }
 private record Anchor(LocalDateTime at,long id){}
 private static Anchor decode(long worker,String cursor){
  if(cursor==null)return null;
  try{
   if(cursor.length()>200||!cursor.matches("[A-Za-z0-9_-]+"))throw FavoriteException.invalid();
   var parts=new String(Base64.getUrlDecoder().decode(cursor),StandardCharsets.UTF_8).split("\\|",-1);
   if(parts.length!=3||Long.parseLong(parts[0])!=worker)throw FavoriteException.invalid();
   long id=Long.parseLong(parts[2]);if(id<=0)throw FavoriteException.invalid();
   return new Anchor(LocalDateTime.parse(parts[1]),id);
  }catch(RuntimeException e){throw FavoriteException.invalid();}
 }
 private static FavoriteResponses.State state(long id,boolean available,Favorite f){
  return new FavoriteResponses.State(id,available,f!=null&&f.isActive(),f==null?0:f.getVersion(),
   f==null||f.getFavoritedAt()==null?null:f.getFavoritedAt().toInstant(ZoneOffset.UTC),
   f==null||f.getUpdatedAt()==null?null:f.getUpdatedAt().toInstant(ZoneOffset.UTC));
 }
 private static String hash(String text){
  try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}
  catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
 }
}
