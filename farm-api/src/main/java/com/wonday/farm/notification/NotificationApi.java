package com.wonday.farm.notification;
import com.wonday.farm.auth.FarmPrincipal;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.util.MultiValueMap;
@RestController
@RequestMapping(value="/api/me/notifications",produces="application/json;charset=UTF-8")
public class NotificationApi {
 private final NotificationService service;public NotificationApi(NotificationService service){this.service=service;}
 private FarmPrincipal require(FarmPrincipal p){if(p==null)throw new NotificationException(HttpStatus.UNAUTHORIZED,"LOGIN_REQUIRED","로그인 상태를 확인해 주세요.");return p;}
 @GetMapping public ResponseEntity<NotificationService.Page> list(@AuthenticationPrincipal FarmPrincipal principal,@RequestParam MultiValueMap<String,String> query){var p=require(principal);if(query.keySet().stream().anyMatch(k->!java.util.Set.of("status","limit","cursor").contains(k)))throw NotificationException.invalid();return ok(service.list(p.memberId(),p.role(),value(query,"status"),value(query,"limit"),value(query,"cursor")));}
 @GetMapping("/summary") public ResponseEntity<NotificationService.Summary> summary(@AuthenticationPrincipal FarmPrincipal principal){var p=require(principal);return ok(service.summary(p.memberId(),p.role()));}
 @PutMapping("/{notificationId}/read") public ResponseEntity<NotificationService.ReadResult> read(@AuthenticationPrincipal FarmPrincipal principal,@PathVariable String notificationId){var p=require(principal);try{if(!notificationId.matches("[1-9][0-9]{0,18}"))throw NotificationException.invalid();return ok(service.read(p.memberId(),p.role(),Long.parseLong(notificationId)));}catch(NumberFormatException e){throw NotificationException.invalid();}}
 private String value(MultiValueMap<String,String> query,String name){var values=query.get(name);if(values==null)return null;if(values.size()!=1)throw NotificationException.invalid();return values.getFirst();}
 private <T>ResponseEntity<T> ok(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
 @ExceptionHandler(NotificationException.class) ResponseEntity<Object> error(NotificationException e){return ResponseEntity.status(e.status).cacheControl(CacheControl.noStore()).body(java.util.Map.of("code",e.code,"message",e.getMessage()));}
}
