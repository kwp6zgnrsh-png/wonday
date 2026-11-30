# 검증 입력과 출처

- `evaluation_inputs.csv.gz`: 공개 기상자료에서 얻은 점수·IF 이상점수·독립 관측특성·실제 경보 겹침의 공통 유효74215개 관측소일. 학습58105개(2016~2023), 평가16110개(2024~2025).
- `input_manifest.json`: 스냅샷SHA256, 원본 구성점수·IF점수·모델·관측특성·경보 연결표의 파일명과 해시, 모델 학습기간.
- `official_warning_intervals.json`: 실제 기상청 통보문으로 복원한 경기도31개 시군의 경보 활성306구간. 주의보와 구분.
- `official_warning_download_manifest.json`: 공개 통보문 검색·수집URL, 검색조건, 원문파일 해시. 원문HTML은 포함하지 않으며 수집 도구로 다시 받을 수 있다.
- `stations.csv`: 공개 농업기상 관측소 정보. 당시 시군 경보구역 연결에 사용.

학습행의경보겹침은수집 범위 밖이므로 빈칸이다. 평가행의 경보0은 정상적인 무경보이고 관측 결측을0으로 채운 값이 아니다. 시설도 같은 외부 기상관측을 사용하는 설계이므로 실내 노출이나 시설 작업중단의 정답이 아니다.

출처:[농촌진흥청 농업기상 관측소](https://weather.rda.go.kr/weather/observationInfo.do), [기상청 과거 특보](https://data.kma.go.kr/data/weatherReport/wsrList.do). 실제 가입자·농장주·작업 취소·보험금 지급 기록이나 인증정보는 포함하지 않는다.
