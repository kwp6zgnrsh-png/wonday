export const CLAIM = {id:101,contractId:301,productName:'가상 보험',status:'APPROVED',openedAt:'2026-12-01T09:00:00+09:00',updatedAt:'2026-12-02T09:00:00+09:00',workDate:'2026-12-01'};
export const APPROVAL = {amount:50000,currency:'KRW',assessmentId:501,targetIndex:'R1',score:60,ruleVersion:'fixture-v1',scheduledAmount:100000,annualLimit:200000,annualRemaining:50000};
export const DECISION = {kind:'CLAIM_DECISION',claimId:101,facts:{claim:CLAIM,rejectionReason:null,approval:APPROVAL}};
export const PAYMENT = {kind:'CLAIM_PAYMENT',claimId:101,facts:{claim:CLAIM,paymentRecordExists:true,amount:50000,currency:'KRW',paymentStatus:'CONFIRMING',requestedAt:'2026-12-02T09:00:00+09:00',paidAt:null}};
export const RESPONSE = {answer:'**50,000원**이 승인됐지만 지급 확인 중이에요. 정확한 입금일은 기록에 없어요.',evidence:[DECISION,PAYMENT],toolsUsed:[{name:'getClaimDecision',claimId:101,outcome:'OK'},{name:'getClaimPayment',claimId:101,outcome:'OK'}],answeredAt:'2026-12-08T10:00:00+09:00'};

const policyText = '제4조(보험금 지급사유)\n기상취소와 기상 기준을 함께 확인합니다.';
export const POLICY = {kind:'POLICY_TERMS',claimId:101,facts:{productVersionId:401,productName:'가상 보험',versionNo:1,scope:'CLAIM',products:[],
 clauses:[{id:`p0-${policyText.length}`,title:'제4조(보험금 지급사유)',text:policyText,startOffset:0,endOffset:policyText.length}]}};
export const POLICY_RESPONSE = {answer:'관련 약관과 실제 심사 결과는 아래 근거에서 확인할 수 있어요.',evidence:[DECISION,POLICY],
 toolsUsed:[{name:'getClaimDecision',claimId:101,outcome:'OK'},{name:'searchPolicyTerms',claimId:101,outcome:'OK'}],answeredAt:RESPONSE.answeredAt};
