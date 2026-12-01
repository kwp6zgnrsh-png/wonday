# ECOD 최종 입력·동결 모델·출처

- `evaluation_inputs.csv.gz`: 현재 최종 ECOD AI1/AI2와 물리점수·관측위험·공식경보가 결합된 74,215개 관측소일. 학습기간 내58,105개, 평가16,110개.
- `input_manifest.json`: 알고리즘·스냅샷 해시·모델 참조 해시·원본 출처. 최종 계산기는 ECOD가 아닌 manifest를 거부한다.
- `weather_evaluation_basis.csv.gz`: AI 점수를 제거한 고정 기상·평가 기준. 기존 관측일·물리점수·정답을 유지하기 위한 기준표이며 결측을 보간하지 않았다.
- `ecod_query_features.csv.gz`: 같은 날짜의 8개 ECOD 입력 특성 및 물리점수·최고점/품질 플래그. `build_inputs.py`와 새 입력 경로 전체 재현 테스트에 사용한다.
- `ai1_ecod_reference.npz`, `ai2_ecod_reference.npz`: 2016~2023년 학습의 정렬 특성·왜도 방향·이상점수 백분위 참조. AI1 58,654행, AI2 63,584행.
- `ecod_model_manifest.json`: 각 참조의 해시·입력 순서·학습기간·원본 특성 해시·원본 ECOD 결과 대조 기록.
- `ecod_rain_calibrations.json`: 고정된 관측소별 학습 강수 보정 기준. 새 입력의 S_R도 같은 기준으로 계산한다.
- `new_weather_example.csv`: 과거 공개 기상의 입력 형식 예시. 실제 취소·지급 실적이 아니다.
- `official_warning_intervals.json`, `official_warning_download_manifest.json`, `stations.csv`: 기존 공식 경보·관측소 근거. AI 교체 때 변경하지 않았다.

저장소 FrozenECOD의 학습 동결 방식을 사용하며 query를 학습분포에 합치는 transductive PyOD 방식이 아니다. 모델의 꼬리분포·왜도·점수 백분위 참조는 새 입력으로 바뀌지 않는다. 현재 결과는 IF가 아니며 원본 ECOD 결과와 재계산 점수를 대조했다.

공통 평가 표본은 이전74,215개를 고정했다. ECOD 학습의 입력 적격 표본 수와 물리·경보 공통 평가 표본 수는 다르다. 학습행의 공식 경보는 수집 범위 밖이므로 빈칸이며, 평가행의 경보0은 결측 대체가 아니다. 시설도 같은 외부 관측소를 사용하는 설계이며 실내 노출·실제 취소 정답이 아니다.

출처: 농촌진흥청 농업기상 관측소 정보, 기상청 과거 특보. 공개 기상 파생자료만 포함하며 가입자·고용주·취소·지급 개인정보나 인증정보는 없다.
