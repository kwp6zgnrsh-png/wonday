# STEP10 유지보수 가이드

- 원본·노션 붙여넣기: `MAINTENANCE_GUIDE.md`
- 인쇄용 HTML·PDF: `MAINTENANCE_GUIDE.html`, `MAINTENANCE_GUIDE.pdf`
- 관리자 화면: `admin-web/src/content/model-maintenance-guide.md`에 원본과 같은 내용을 배포한다. 기존 관리자 화면의 문서 경로를 유지한다.

## 변경 범위

2026-12-03 v2.0. 기존 0~5장과 1.1~3.6 등 세부 구성을 유지한다. 실제 지급은 선택 사유 하나, 연구 성능평가는 기존 종합 비교로 구분한다. 1년 가입·통합 연 보험료 139,000원·12회 분납, 취소 실적 학습의 전체 작업일 분모, 사유별 확률의 이중 지급 방지, 분납·메시지·개인정보·계약 버전 점검을 반영한다.

이 변경은 문서 교체이며 점수·ECOD 자산·지급 경계·보험료 산정·보험서버 송수신 코드의 변경이 아니다. 취소 실적 학습·승인·모니터링 주기는 운영 제안이다. 미배포 약관·개인정보 문서 수정안은 이 변경에 포함하지 않는다.

## 문서 재생성

1. `MAINTENANCE_GUIDE.md`를 편집한다.
2. 저장소 루트에서 `python worker/docs/step10/build_guide.py`를 실행한다. Python 표준 라이브러리만 사용하며 HTML과 관리자 화면 원본을 동기화한다.
3. Playwright 및 Chromium이 설치된 Node 환경에서 `node worker/docs/step10/build_pdf.cjs`를 실행한다. 기존 Edge를 이용하려면 `EDGE_EXECUTABLE` 환경변수를 실행 파일 경로로 지정한다. 한국어 맑은 고딕 폰트가 설치된 환경을 권장한다.
4. PDF 전 페이지를 렌더링해 잘림·표·한국어를 확인한 후 함께 커밋한다. 브라우저·폰트 버전에 따라 페이지 나눔은 달라질 수 있다.

노션 본문은 Markdown 원본을 사용한다. 분납표의 연 합계는 `11,600×11+11,400=139,000원`이다.
