import copy
import json
import os
from pathlib import Path
import unittest

from worker.app.assessment import Assessment


class DailyRainfallContractTests(unittest.TestCase):
    """보험 서버의 공식 일강수량 요청과 워커 사이의 계약을 검증한다."""

    @classmethod
    def setUpClass(cls):
        project_root = Path(__file__).resolve().parents[2]

        default_path = (
            project_root
            / "insurance-api"
            / "build"
            / "contracts"
            / "official-daily-rainfall-r1.json"
        )

        request_path = Path(
            os.environ.get(
                "INSURANCE_WEATHER_CONTRACT_PATH",
                str(default_path),
            )
        )

        if not request_path.is_file():
            raise RuntimeError(
                "보험 서버의 계약 테스트 요청 파일이 없습니다. "
                "WeatherDailyRainfallContractTest를 먼저 실행하세요. "
                f"확인 경로: {request_path}"
            )

        cls.request = json.loads(
            request_path.read_text(encoding="utf-8")
        )

        cls.engine = Assessment()

    def test_java_request_with_official_zero_is_calculated(self):
        """Java가 만든 공식 0mm 요청은 수정 없이 계산할 수 있다."""
        request = copy.deepcopy(self.request)

        self.assertEqual(request["schema_version"], "weather-score.v1")
        self.assertEqual(request["station_code"], "486803A001")
        self.assertEqual(request["cancellation_reason"], "RAIN")
        self.assertEqual(request["work"]["work_date"], "2026-07-15")
        self.assertEqual(request["work"]["timezone"], "Asia/Seoul")
        self.assertEqual(len(request["observations"]), 199)

        official = request["official_daily_rainfall"]

        self.assertEqual(len(official), 1)
        self.assertEqual(official[0]["station_code"], "486803A001")
        self.assertEqual(official[0]["observation_date"], "2026-07-14")
        self.assertEqual(official[0]["daily_rain_mm"], 0)
        self.assertEqual(official[0]["data_status"], "VALID")

        result = self.engine.assess(request)

        self.assertEqual(
            result["status"],
            "CALCULATED",
            json.dumps(result, ensure_ascii=False),
        )
        self.assertEqual(result["target_index"], "R1")
        self.assertEqual(result["request_id"], request["request_id"])
        self.assertEqual(
            result["claim_case_id"],
            request["claim_case_id"],
        )
        self.assertIsNone(result["reason"])
        self.assertIsNotNone(result["score"])
        self.assertGreaterEqual(result["score"], 0)
        self.assertLessEqual(result["score"], 100)

    def test_same_request_without_official_evidence_is_pending(self):
        """같은 관측자료라도 공식 근거가 없으면 자정의 0을 추정하지 않는다."""
        request = copy.deepcopy(self.request)

        # 관측자료는 그대로 두고 공식 일강수량 근거만 제거한다.
        request["official_daily_rainfall"] = []

        self.assertEqual(
            request["observations"],
            self.request["observations"],
        )

        result = self.engine.assess(request)

        self.assertEqual(
            result["status"],
            "PENDING",
            json.dumps(result, ensure_ascii=False),
        )
        self.assertEqual(result["target_index"], "R1")
        self.assertEqual(result["reason"], "INSUFFICIENT_WEATHER")
        self.assertIsNone(result["score"])

        self.assertIn(
            "prior_24h_rain_mm",
            result["data_quality"]["missing_features"],
        )


if __name__ == "__main__":
    unittest.main()