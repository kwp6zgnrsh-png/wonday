package com.wonday.farm.favorite;
import jakarta.persistence.*;
import lombok.*;
@Entity @Table(name="worker_job_favorite_receipt")
@Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class FavoriteReceipt {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="worker_id",nullable=false) private long workerId;
 @Column(name="request_key",nullable=false,length=36) private String requestKey;
 @Column(name="request_fingerprint",nullable=false,length=64) private String fingerprint;
 @Column(name="response_payload",nullable=false,columnDefinition="TEXT") private String payload;
 public FavoriteReceipt(long workerId,String key,String fingerprint,String payload){
  this.workerId=workerId;this.requestKey=key;this.fingerprint=fingerprint;this.payload=payload;
 }
}
