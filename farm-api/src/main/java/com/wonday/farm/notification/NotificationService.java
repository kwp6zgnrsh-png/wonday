package com.wonday.farm.notification;
import com.wonday.farm.member.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import com.wonday.farm.work.validation.WorkApplicantCursor;
@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class NotificationService {
 private final JdbcTemplate jdbc;private final MemberRepository members;private final Clock clock;
 public NotificationService(JdbcTemplate jdbc,MemberRepository members,@Qualifier("jobClock")Clock clock){this.jdbc=jdbc;this.members=members;this.clock=clock;}
 public record Item(long notificationId,String kind,long applicationId,long jobPostingId,long workScheduleId,String title,String workerName,LocalDate workDate,OffsetDateTime occurredAt,OffsetDateTime readAt){}
 public record Page(List<Item> items,String nextCursor,boolean hasMore){}
 public record Summary(long unreadCount){}
 public record ReadResult(long notificationId,OffsetDateTime readAt){}
 private void member(long id,MemberRole role){if(role==null||id<=0)throw denied();members.findById(id).filter(m->m.memberRole().orElse(null)==role).orElseThrow(NotificationService::denied);}
 private static NotificationException denied(){return new NotificationException(HttpStatus.FORBIDDEN,"NOTIFICATION_SESSION_CHANGED","로그인 계정과 역할을 다시 확인해 주세요.");}
 public Summary summary(long id,MemberRole role){member(id,role);Long n=jdbc.queryForObject("select count(*) from farm_notification where recipient_id=? and recipient_role=? and read_at_utc is null",Long.class,id,role.name());return new Summary(n==null?0:n);}
 public Page list(long id,MemberRole role,String filter,String limit,String cursor){
  member(id,role);String state=filter==null?"ALL":filter;if(!Set.of("ALL","READ","UNREAD").contains(state))throw NotificationException.invalid();if(limit!=null&&!limit.matches("[0-9]{1,3}"))throw NotificationException.invalid();int size=limit==null?20:Integer.parseInt(limit);if(size<1||size>100)throw NotificationException.invalid();
  Long anchor;try{anchor=WorkApplicantCursor.decode(cursor,id,0,0,role.name()+":"+state);}catch(com.wonday.farm.work.exception.WorkApplicantException e){throw new NotificationException(HttpStatus.BAD_REQUEST,"INVALID_CURSOR","알림을 처음부터 다시 조회해 주세요.");}
  var rows=jdbc.query("select * from farm_notification where recipient_id=? and recipient_role=? and (case ? when 'READ' then read_at_utc is not null when 'UNREAD' then read_at_utc is null else true end) and (? is null or id<?) order by id desc limit ?",(rs,n)->new Item(rs.getLong("id"),rs.getString("kind"),rs.getLong("application_id"),rs.getLong("job_posting_id"),rs.getLong("work_schedule_id"),rs.getString("title"),rs.getString("worker_name"),rs.getObject("work_date",LocalDate.class),rs.getObject("occurred_at_utc",LocalDateTime.class).atOffset(ZoneOffset.UTC),rs.getObject("read_at_utc",LocalDateTime.class)==null?null:rs.getObject("read_at_utc",LocalDateTime.class).atOffset(ZoneOffset.UTC)),id,role.name(),state,anchor,anchor,size+1);
  boolean more=rows.size()>size;var visible=List.copyOf(rows.subList(0,Math.min(rows.size(),size)));return new Page(visible,more?WorkApplicantCursor.encode(id,0,0,role.name()+":"+state,visible.getLast().notificationId()):null,more);
 }
 @Transactional public ReadResult read(long id,MemberRole role,long notification){
  member(id,role);if(notification<=0)throw NotificationException.invalid();var now=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
  jdbc.update("update farm_notification set read_at_utc=coalesce(read_at_utc,?) where id=? and recipient_id=? and recipient_role=?",now,notification,id,role.name());
  var rows=jdbc.query("select read_at_utc from farm_notification where id=? and recipient_id=? and recipient_role=? for update",(rs,n)->rs.getObject(1,LocalDateTime.class),notification,id,role.name());
  if(rows.isEmpty())throw new NotificationException(HttpStatus.NOT_FOUND,"NOTIFICATION_NOT_FOUND","본인의 알림을 찾을 수 없습니다.");return new ReadResult(notification,rows.getFirst().atOffset(ZoneOffset.UTC));
 }
}
