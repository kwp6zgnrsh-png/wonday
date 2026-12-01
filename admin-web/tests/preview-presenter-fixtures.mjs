// 기존 퍼블리싱의 순수 렌더링 회귀 검증에만 사용하는 계약 fixture다.
// 앱은 이 함수를 가져오지 않고 보험 서버 계약 응답을 전달한다.
export function contractsFromCases(cases) {
  return [...new Map(cases.map(item=>[item.claim.contractId, {id:item.claim.contractId,memberId:item.claim.memberId,memberName:item.claim.memberName,
    productVersionId:1,productCode:"TEST",productName:item.claim.productName,productVersionNo:1,status:"ACTIVE",
    acceptedAt:"2026-11-01T00:00:00+09:00",coverageFrom:"2026-11-01T00:00:00+09:00",coverageTo:"2027-02-01T00:00:00+09:00"}])).values()];
}
