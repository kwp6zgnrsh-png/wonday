// 실제 지원 후 보험 안내(farm-insurance-guide) 단위 테스트 공용 값. *.test.mjs가 아니므로 단독 테스트로 실행되지 않는다.
// 모든 응답은 가상 값이며 실제 농업·보험 서버로 요청하지 않는다.
export const INS_URL = "/api/farm/me/insurance-status";
export const INS_TIMEOUT = 8000;
export const STATUSES = ["INSURED", "NOT_INSURED", "LINK_REQUIRED"];
export const LINK_NOTICE = /보험 앱에서 농업 계정 연결 상태를 확인해 주세요/;
export const ERROR_NOTICE = /보험 가입 여부는 확인하지 못했어요/;
export const PENDING_NOTICE = /보험 가입 상태를 확인하고 있어요/;
