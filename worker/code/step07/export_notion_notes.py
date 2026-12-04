"""Export Step07 notes; Step06 stays in its single canonical FINAL_POLICY.md."""
from pathlib import Path

HERE=Path(__file__).resolve().parent
DOCS=HERE.parents[1]/'docs'


def run():
    report=(DOCS/'step07/FINAL_REPORT.md').read_text(encoding='utf-8').split('## 실행 및 파일')[0]
    report=report.replace('# Step07. ECOD 최종 성능·보험금·보험료','# 07. ECOD 모델 비교·보험금·보험료 — 최종 정리',1)
    (DOCS/'step07/NOTION.md').write_text(report.rstrip()+'\n',encoding='utf-8',newline='\n')
    print('Step07 note regenerated. Step06 remains in worker/docs/step06/FINAL_POLICY.md.')


if __name__=='__main__':run()
