package com.wonday.farm.resume;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.member.MemberRole;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.dao.DataIntegrityViolationException;

@RestController @RequestMapping(value="/api/me/resume",produces="application/json;charset=UTF-8")
public class ResumeApi {
    private final ResumeService service;
    public ResumeApi(ResumeService service){this.service=service;}
    @GetMapping public ResponseEntity<ResumeService.View> get(@AuthenticationPrincipal FarmPrincipal member){return ok(service.get(worker(member)));}
    @PutMapping(consumes="application/json") public ResponseEntity<ResumeService.View> put(@AuthenticationPrincipal FarmPrincipal member,@RequestBody ResumeService.Input input){return ok(service.put(worker(member),input));}
    private long worker(FarmPrincipal p){if(p==null||p.memberId()<=0||p.role()!=MemberRole.WORKER)throw new ResumeException(HttpStatus.FORBIDDEN,"WORKER_ROLE_REQUIRED","근로자 본인 이력서만 관리할 수 있습니다.");return p.memberId();}
    private ResponseEntity<ResumeService.View> ok(ResumeService.View v){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(v);}
    record Error(String code,String message){}
    @ExceptionHandler(ResumeException.class) ResponseEntity<Error> error(ResumeException e){return ResponseEntity.status(e.status).cacheControl(CacheControl.noStore()).body(new Error(e.code,e.getMessage()));}
    @ExceptionHandler(HttpMessageNotReadableException.class) ResponseEntity<Error> invalid(){return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).body(new Error("INVALID_RESUME","이력서 입력 형식을 확인해 주세요."));}
    @ExceptionHandler(DataIntegrityViolationException.class) ResponseEntity<Error> conflict(){return ResponseEntity.status(409).cacheControl(CacheControl.noStore()).body(new Error("RESUME_WRITE_CONFLICT","최신 이력서와 작성 내용을 다시 비교해 주세요."));}
}
