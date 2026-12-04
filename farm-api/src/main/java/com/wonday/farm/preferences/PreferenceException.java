package com.wonday.farm.preferences;
import org.springframework.http.HttpStatus;
public class PreferenceException extends RuntimeException {
 private final HttpStatus status; private final String code;
 public PreferenceException(HttpStatus status,String code,String message){super(message);this.status=status;this.code=code;}
 public HttpStatus status(){return status;} public String code(){return code;}
 static PreferenceException invalid(){return new PreferenceException(HttpStatus.BAD_REQUEST,"INVALID_PREFERENCES","지역·품목·작업군과 조회 버전을 확인해 주세요.");}
}
