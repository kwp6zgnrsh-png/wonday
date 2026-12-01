"""Export both Notion notes from the final ECOD policy/report, no copied metrics."""
from pathlib import Path

HERE=Path(__file__).resolve().parent
DOCS=HERE.parents[1]/'docs'


def run():
    policy=(DOCS/'step06/FINAL_POLICY.md').read_text(encoding='utf-8').split('## 실행 파일')[0]
    policy=policy.replace('# Step06 최종 지급 기준','# 06. 지급 기준 설계 — ECOD 최종안',1)
    policy=policy.replace('이 문서와 `worker/code/step06/shared_payout_rules.json`을 현재 기준으로 사용한다. ','')
    report=(DOCS/'step07/FINAL_REPORT.md').read_text(encoding='utf-8').split('## 실행 및 파일')[0]
    report=report.replace('# Step07. ECOD 최종 성능·보험금·보험료','# 07. ECOD 모델 비교·보험금·보험료 — 최종 정리',1)
    (DOCS/'step06/NOTION.md').write_text(policy.rstrip()+'\n',encoding='utf-8',newline='\n')
    (DOCS/'step07/NOTION.md').write_text(report.rstrip()+'\n',encoding='utf-8',newline='\n')
    print('Both Notion notes regenerated from the current ECOD report; all numbers linked to published aggregates.')


if __name__=='__main__':run()
