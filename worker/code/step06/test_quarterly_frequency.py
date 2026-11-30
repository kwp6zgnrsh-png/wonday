import unittest
from collections import Counter

from quarterly_frequency import quarter, increment, summarize

RULE = {"R1":[40,50,60], "R2":[90,95,98], "rates":[.3,.6,.9]}


class QuarterlyTests(unittest.TestCase):
    def test_calendar_quarter_boundaries_and_leap_day(self):
        for day, expected in (("2024-01-01",1),("2024-02-29",1),("2024-03-31",1),
                              ("2024-04-01",2),("2024-06-30",2),("2024-07-01",3),
                              ("2024-09-30",3),("2024-10-01",4),("2024-12-31",4)):
            self.assertEqual(quarter(day),expected)

    def test_hazard_overlap_is_counted_once_and_tiers_are_exclusive(self):
        c=Counter()
        for a,b in ((0,0),(40,0),(50,90),(60,98)):
            increment(c,RULE,a,b)
        r=summarize(c,45)
        self.assertEqual((r["valid_days"],r["trigger_days"],r["r1_days"],r["r2_days"],r["overlap_days"]),(4,3,3,2,2))
        self.assertEqual([r[f"stage_{s}"] for s in (30,60,90)],[1,1,1])
        self.assertEqual(r["reference_events"],33.75)

    def test_missing_data_is_never_a_zero_risk_day(self):
        with self.assertRaises(ValueError):
            increment(Counter(),RULE,None,0)
        with self.assertRaises(ValueError):
            summarize(Counter(),45)


if __name__ == "__main__":
    unittest.main()
