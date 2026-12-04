package com.wonday.farm.preferences;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.List;
@Entity @Table(name="worker_job_preferences")
public class WorkerPreferences {
 @Id @Column(name="member_id") private Long memberId;
 @Column(name="region_codes",nullable=false,columnDefinition="text") private String regions="";
 @Column(name="crop_codes",nullable=false,columnDefinition="text") private String crops="";
 @Column(name="work_group_ids",nullable=false,length=255) private String groups="";
 @Column(nullable=false) private int version;
 @Column(name="updated_at_utc",nullable=false) private LocalDateTime updatedAt;
 protected WorkerPreferences(){} public WorkerPreferences(long memberId){this.memberId=memberId;}
 public List<String> regions(){return split(regions);} public List<String> crops(){return split(crops);} public List<String> groups(){return split(groups);}
 public int version(){return version;} public LocalDateTime updatedAt(){return updatedAt;}
 private static List<String> split(String value){return value.isEmpty()?List.of():List.of(value.split(","));}
 public void replace(List<String> regions,List<String> crops,List<String> groups,LocalDateTime at){this.regions=String.join(",",regions);this.crops=String.join(",",crops);this.groups=String.join(",",groups);this.updatedAt=at;this.version++;}
}
