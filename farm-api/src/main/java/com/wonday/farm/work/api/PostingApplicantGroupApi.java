package com.wonday.farm.work.api;
import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.work.service.PostingApplicantGroupService;
import com.wonday.farm.work.exception.WorkApplicantException;
import org.springframework.http.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping(value="/api/job-postings/{jobPostingId}/applicant-groups",produces="application/json;charset=UTF-8")
public class PostingApplicantGroupApi {
 private final PostingApplicantGroupService service;
 public PostingApplicantGroupApi(PostingApplicantGroupService service){this.service=service;}
 @GetMapping public ResponseEntity<PostingApplicantGroupService.Page> list(@AuthenticationPrincipal FarmPrincipal principal,@PathVariable String jobPostingId,@RequestParam MultiValueMap<String,String> query){
  if(principal==null)throw new AccessDeniedException("Employer session required");long posting;
  try{if(!jobPostingId.matches("[1-9][0-9]{0,18}"))throw WorkApplicantException.invalid();posting=Long.parseLong(jobPostingId);}catch(NumberFormatException e){throw WorkApplicantException.invalid();}
  if(query.keySet().stream().anyMatch(k->!java.util.Set.of("status","limit","cursor").contains(k)))throw WorkApplicantException.invalid();
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.list(principal.memberId(),posting,value(query,"status"),value(query,"limit"),value(query,"cursor")));
 }
 private static String value(MultiValueMap<String,String> query,String name){var values=query.get(name);if(values==null)return null;if(values.size()!=1)throw WorkApplicantException.invalid();return values.getFirst();}
}
