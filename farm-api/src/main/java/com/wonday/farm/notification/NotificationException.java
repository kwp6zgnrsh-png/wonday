package com.wonday.farm.notification;
import org.springframework.http.HttpStatus;
public class NotificationException extends RuntimeException {
 public final HttpStatus status;public final String code;
 public NotificationException(HttpStatus status,String code,String message){super(message);this.status=status;this.code=code;}
 public static NotificationException invalid(){return new NotificationException(HttpStatus.BAD_REQUEST,"INVALID_NOTIFICATION_REQUEST","알림 조회 조건을 확인해 주세요.");}
}
