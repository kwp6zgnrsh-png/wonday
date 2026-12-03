package com.wonday.farm.favorite;
import java.time.LocalDateTime;
import com.wonday.farm.job.entity.JobPosting;
import jakarta.persistence.*;
import lombok.*;
@Entity @Table(name="worker_job_favorite")
@Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class Favorite {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="worker_id",nullable=false) private long workerId;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="job_posting_id") private JobPosting posting;
 @Column(nullable=false) private boolean active;
 @Column(name="favorite_version",nullable=false) private long version;
 @Column(name="favorited_at_utc",nullable=false) private LocalDateTime favoritedAt;
 @Column(name="updated_at_utc",nullable=false) private LocalDateTime updatedAt;
 public Favorite(long workerId,JobPosting posting,LocalDateTime now){
  this.workerId=workerId;this.posting=posting;this.active=true;this.version=1;this.favoritedAt=now;this.updatedAt=now;
 }
 public void change(boolean desired,LocalDateTime now){
  if(active==desired)return;
  if(version==Long.MAX_VALUE)throw FavoriteException.conflict("FAVORITE_VERSION_EXHAUSTED");
  active=desired;version++;updatedAt=now;if(desired)favoritedAt=now;
 }
}
