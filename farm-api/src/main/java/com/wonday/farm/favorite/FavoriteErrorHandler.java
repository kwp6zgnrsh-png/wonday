package com.wonday.farm.favorite;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.dao.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MissingServletRequestParameterException;
@RestControllerAdvice(assignableTypes=FavoriteApi.class)
public class FavoriteErrorHandler{
 record Error(String code,String message){}
 private ResponseEntity<Error>error(HttpStatus status,String code){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new Error(code,"찜 상태를 확인한 뒤 다시 진행해 주세요."));}
 @ExceptionHandler(FavoriteException.class)ResponseEntity<Error>expected(FavoriteException e){return error(e.status(),e.code());}
 @ExceptionHandler(AccessDeniedException.class)ResponseEntity<Error>forbidden(){return error(HttpStatus.FORBIDDEN,"WORKER_ROLE_REQUIRED");}
 @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class,MissingServletRequestParameterException.class})
 ResponseEntity<Error>invalid(){return error(HttpStatus.BAD_REQUEST,"INVALID_REQUEST");}
 @ExceptionHandler({DataIntegrityViolationException.class,TransientDataAccessException.class})
 ResponseEntity<Error>conflict(){return error(HttpStatus.SERVICE_UNAVAILABLE,"FAVORITE_RESULT_UNAVAILABLE");}
 @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)ResponseEntity<Error>media(){return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"INVALID_REQUEST");}
 @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)ResponseEntity<Error>method(){return error(HttpStatus.METHOD_NOT_ALLOWED,"INVALID_REQUEST");}
 @ExceptionHandler(Exception.class)ResponseEntity<Error>unknown(){return error(HttpStatus.INTERNAL_SERVER_ERROR,"INTERNAL_SERVER_ERROR");}
}
