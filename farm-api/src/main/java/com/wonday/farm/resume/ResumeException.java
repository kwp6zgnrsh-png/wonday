package com.wonday.farm.resume;
import org.springframework.http.HttpStatus;
public class ResumeException extends RuntimeException {
    public final HttpStatus status; public final String code;
    public ResumeException(HttpStatus status,String code,String message){super(message);this.status=status;this.code=code;}
}
