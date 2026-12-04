package com.wonday.farm.notification;
import java.time.*;
import java.time.temporal.ChronoUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
// 원본 저장과 같은 트랜잭션이다. 실패는 원본까지 롤백하며 동일 사건은 기존 읽음 상태를 보존한다.
@Service
@Transactional(propagation=Propagation.MANDATORY)
public class NotificationWriter {
 private final JdbcTemplate jdbc;private final Clock clock;private final jakarta.persistence.EntityManager entities;
 public NotificationWriter(JdbcTemplate jdbc,@Qualifier("jobClock")Clock clock,jakarta.persistence.EntityManager entities){this.jdbc=jdbc;this.clock=clock;this.entities=entities;}
 private static final String FROM=" from application app join work_schedule s on s.id=app.work_schedule_id join job_posting p on p.id=s.job_posting_id join member worker on worker.id=app.worker_id left join work_assignment a on a.application_id=app.id ";
 private void emit(String kind,String key,long applicationId,boolean employer){
  entities.flush();
  String recipient=employer?"p.employer_id":"app.worker_id",role=employer?"EMPLOYER":"WORKER";
  jdbc.update("insert into farm_notification(recipient_id,recipient_role,event_key,kind,application_id,job_posting_id,work_schedule_id,title,worker_name,work_date,occurred_at_utc) select "+recipient+",?,?,?,app.id,p.id,s.id,p.title,"+(employer?"worker.name":"null")+",coalesce(a.agreed_work_date,s.work_date),?"+FROM+" where app.id=? on duplicate key update id=farm_notification.id",role,key,kind,LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS),applicationId);
 }
 public void applied(long application){emit("APPLICATION_RECEIVED","apply:"+application,application,true);}
 public void selected(long application,long assignment){emit("SELECTED","selected:"+assignment,application,false);}
 public void changed(long schedule,int version){
  var ids=jdbc.queryForList("select id from application where work_schedule_id=? and is_current=1 and status='PENDING' order by id",Long.class,schedule);
  for(long app:ids)emit("TERMS_CHANGED","terms:"+schedule+":"+version+":"+app,app,false);
 }
 public void closed(long application,long closure){emit("NOT_SELECTED","closed:"+closure+":"+application,application,false);}
 public void cancelledSchedule(long schedule,int version){var ids=jdbc.queryForList("select id from application where work_schedule_id=? and is_current=1 and status='PENDING' order by id",Long.class,schedule);for(long app:ids)cancelledPending(app,"schedule:"+schedule+":"+version);}
 public void cancelledPending(long application,String operation){emit("WORK_CANCELLED","cancel:"+operation+":"+application,application,false);}
 public void assignmentChanged(long assignment,long change,boolean early){
  var ids=jdbc.queryForList("select application_id from work_assignment where id=?",Long.class,assignment);
  for(long app:ids)emit(early?"EARLY_ENDED":"WORK_CANCELLED","change:"+change,app,false);
 }
 public void completed(long assignment){var ids=jdbc.queryForList("select application_id from work_assignment where id=?",Long.class,assignment);for(long app:ids)emit("COMPLETED","completed:"+assignment,app,false);}
}
