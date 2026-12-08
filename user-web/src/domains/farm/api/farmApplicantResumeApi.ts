import {FarmApplicantError,readApplicantResource} from "./farmApplicantApi";
import {parseResume} from "./farmResumeApi";
export function getApplicantResume(memberId:number,postingId:number,scheduleId:number,applicationId:number,workerId:number,signal:AbortSignal){
 if(![postingId,scheduleId,applicationId,workerId].every(id=>Number.isSafeInteger(id)&&id>0))throw new FarmApplicantError("지원자를 확인해 주세요.",400);
 return readApplicantResource(memberId,`${postingId}/schedules/${scheduleId}/applications/${applicationId}/resume`,signal,value=>{
  if(!value||typeof value!=="object")throw new FarmApplicantError("이력서 응답을 확인하지 못했어요.");
  const v=value as Record<string,unknown>;
  if(v.applicationId!==applicationId||v.workerId!==workerId)throw new FarmApplicantError("이력서 대상이 일치하지 않아요.");
  return parseResume(v.resume);
 });
}
