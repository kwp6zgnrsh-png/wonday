package com.wonday.farm.resume;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity @Table(name="worker_resume")
public class WorkerResume {
    @Id @Column(name="member_id") private Long memberId;
    @Column(nullable=false,length=800) private String summary;
    @Column(nullable=false,length=800) private String experience;
    @Column(name="vehicle_ownership",length=16) private String vehicleOwnership;
    @Column(name="resume_version",nullable=false) private int version;
    @Column(name="updated_at_utc",nullable=false) private LocalDateTime updatedAt;
    protected WorkerResume() {}
    public WorkerResume(long memberId) { this.memberId=memberId; }
    public void replace(String summary,String experience,String vehicleOwnership,LocalDateTime now) {
        this.summary=summary;this.experience=experience;this.vehicleOwnership=vehicleOwnership;this.version++;this.updatedAt=now;
    }
    public String summary(){return summary;} public String experience(){return experience;}
    public String vehicleOwnership(){return vehicleOwnership;} public int version(){return version;}
    public LocalDateTime updatedAt(){return updatedAt;}
}
