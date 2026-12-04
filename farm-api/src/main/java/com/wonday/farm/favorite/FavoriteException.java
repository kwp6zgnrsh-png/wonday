package com.wonday.farm.favorite;
import org.springframework.http.HttpStatus;
public class FavoriteException extends RuntimeException {
 private final HttpStatus status;private final String code;
 public FavoriteException(HttpStatus status,String code){super("찜 상태를 확인한 뒤 다시 진행해 주세요.");this.status=status;this.code=code;}
 public HttpStatus status(){return status;}public String code(){return code;}
 public static FavoriteException invalid(){return new FavoriteException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST");}
 public static FavoriteException conflict(String code){return new FavoriteException(HttpStatus.CONFLICT,code);}
}
