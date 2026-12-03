package com.wonday.farm.favorite;
import java.util.*;
import com.wonday.farm.auth.FarmPrincipal;
import org.springframework.http.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
@RestController
@RequestMapping(value="/api/me/favorites",produces="application/json;charset=UTF-8")
public class FavoriteApi{
 private final FavoriteService service;
 public FavoriteApi(FavoriteService service){this.service=service;}
 @GetMapping public ResponseEntity<FavoriteResponses.Page> page(@AuthenticationPrincipal FarmPrincipal worker,
  @RequestParam(defaultValue="20")int limit,@RequestParam(required=false)String cursor){return ok(service.page(id(worker),limit,cursor));}
 @GetMapping("/summary")public ResponseEntity<FavoriteResponses.Count> count(@AuthenticationPrincipal FarmPrincipal worker){return ok(service.count(id(worker)));}
 @GetMapping("/status")public ResponseEntity<FavoriteResponses.States> states(@AuthenticationPrincipal FarmPrincipal worker,@RequestParam String postingIds){
  if(postingIds.length()>2000||!postingIds.matches("[1-9][0-9]*(,[1-9][0-9]*){0,99}"))throw FavoriteException.invalid();
  try{return ok(service.states(id(worker),Arrays.stream(postingIds.split(",")).map(Long::parseLong).toList()));}
  catch(NumberFormatException ex){throw FavoriteException.invalid();}
 }
 @RequestMapping(value="/{postingId}",method={RequestMethod.PUT,RequestMethod.DELETE},consumes="application/json")
 public ResponseEntity<FavoriteResponses.State> change(@AuthenticationPrincipal FarmPrincipal worker,@PathVariable long postingId,
  @RequestHeader HttpHeaders headers,@RequestBody JsonNode body,jakarta.servlet.http.HttpServletRequest request){
  var keys=headers.get("Idempotency-Key");var version=body==null?null:body.get("expectedVersion");
  if(keys==null||keys.size()!=1||body==null||!body.isObject()||body.size()!=1||version==null||!version.isIntegralNumber()||!version.canConvertToLong()||version.asLong()<0)throw FavoriteException.invalid();
  return ok(service.change(id(worker),postingId,"PUT".equals(request.getMethod()),version.asLong(),keys.getFirst()));
 }
 private static long id(FarmPrincipal principal){if(principal==null)throw new AccessDeniedException("Worker required");return principal.memberId();}
 private static <T>ResponseEntity<T>ok(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
}
