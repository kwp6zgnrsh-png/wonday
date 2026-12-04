package com.wonday.farm.preferences;
import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.member.MemberRole;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.JsonNode;
@RestController @RequestMapping(value="/api/me/job-preferences",produces="application/json;charset=UTF-8")
public class PreferenceApi {
 private final PreferenceService service;public PreferenceApi(PreferenceService service){this.service=service;}
 @GetMapping public ResponseEntity<PreferenceService.View> get(@AuthenticationPrincipal FarmPrincipal member){return ok(service.get(worker(member)));}
 @PutMapping(consumes="application/json") public ResponseEntity<PreferenceService.View> put(@AuthenticationPrincipal FarmPrincipal member,@RequestBody JsonNode body){
  long id=worker(member);var version=body==null?null:body.get("expectedVersion");
  if(body==null||!body.isObject()||body.size()!=4||version==null||!version.isIntegralNumber()||!version.canConvertToInt()||version.intValue()<0)throw PreferenceException.invalid();
  return ok(service.put(id,new PreferenceService.Input(version.intValue(),codes(body,"regions",100),codes(body,"cropCodes",100),codes(body,"workGroupIds",6))));
 }
 private List<String> codes(JsonNode body,String field,int max){var array=body.get(field);if(array==null||!array.isArray()||array.size()>max)throw PreferenceException.invalid();var result=new ArrayList<String>();for(var node:array){if(!node.isTextual())throw PreferenceException.invalid();result.add(node.asText());}return result;}
 private long worker(FarmPrincipal p){if(p==null||p.memberId()<=0||p.role()!=MemberRole.WORKER)throw new PreferenceException(HttpStatus.FORBIDDEN,"WORKER_ROLE_REQUIRED","근로자 본인의 관심 조건만 조회·저장할 수 있습니다.");return p.memberId();}
 private <T>ResponseEntity<T> ok(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
 public record Error(String code,String message){}
 @ExceptionHandler(PreferenceException.class) ResponseEntity<Error> error(PreferenceException e){return ResponseEntity.status(e.status()).cacheControl(CacheControl.noStore()).body(new Error(e.code(),e.getMessage()));}
 @ExceptionHandler(HttpMessageNotReadableException.class) ResponseEntity<Error> invalid(){return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).body(new Error("INVALID_PREFERENCES","관심 조건의 입력 형식을 확인해 주세요."));}
 @ExceptionHandler(DataIntegrityViolationException.class) ResponseEntity<Error> conflict(){return ResponseEntity.status(409).cacheControl(CacheControl.noStore()).body(new Error("PREFERENCES_WRITE_CONFLICT","최신 관심 조건과 작성 내용을 다시 비교해 주세요."));}
}
