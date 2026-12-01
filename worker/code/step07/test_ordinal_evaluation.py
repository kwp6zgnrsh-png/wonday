import csv
import json
import tempfile
import unittest
from pathlib import Path

import numpy as np

from evaluate_final_design import ordinal_metrics,binary_metrics
from ordinal_weather_reference import reference_grades,aggregate_exposure,apparent_matrix
import sys
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from step03.weather_component_scores import apparent_temperature

SPEC=json.loads((Path(__file__).parent/'ordinal_reference.json').read_text(encoding='utf-8'))


def physical(**updates):
    f=dict(raw_work_rain_mm=0.,raw_wet_minutes=0,raw_max_3h_rain_mm=0.,
        wind_advisory_minutes=0,wind_warning_minutes=0,
        heat_grade1_threshold_minutes=0,heat_grade2_threshold_minutes=0,heat_grade3_threshold_minutes=0)
    f.update(updates);return f


class OrdinalTests(unittest.TestCase):
    def test_rain_strength_and_long_exposure(self):
        self.assertEqual(reference_grades(physical(raw_max_3h_rain_mm=30),SPEC),(1,0,0))
        self.assertEqual(reference_grades(physical(raw_max_3h_rain_mm=60),SPEC),(2,0,0))
        self.assertEqual(reference_grades(physical(raw_max_3h_rain_mm=90),SPEC),(3,0,0))
        self.assertEqual(reference_grades(physical(raw_work_rain_mm=10,raw_wet_minutes=120),SPEC),(1,0,0))
        self.assertEqual(reference_grades(physical(raw_work_rain_mm=10,raw_wet_minutes=110),SPEC),(0,0,0))

    def test_same_temperature_exposure_threshold(self):
        self.assertEqual(reference_grades(physical(heat_grade1_threshold_minutes=60),SPEC),(0,0,1))
        self.assertEqual(reference_grades(physical(heat_grade1_threshold_minutes=50),SPEC),(0,0,0))
        self.assertEqual(reference_grades(physical(heat_grade2_threshold_minutes=60),SPEC),(0,0,2))
        self.assertEqual(reference_grades(physical(heat_grade3_threshold_minutes=10),SPEC),(0,0,3))

    def test_reference_never_reads_model_scores(self):
        f=physical(heat_grade2_threshold_minutes=60)
        expected=reference_grades(f,SPEC)
        f.update(S_H=0,S_AI2=0,R2=0,payout_rate=0)
        self.assertEqual(reference_grades(f,SPEC),expected)
        f.update(S_H=100,S_AI2=100,R2=100,payout_rate=.9)
        self.assertEqual(reference_grades(f,SPEC),expected)

    def test_duration_sensitivity_monotone(self):
        f=physical(heat_grade2_threshold_minutes=60,heat_grade1_threshold_minutes=120,
                   wind_advisory_minutes=60,raw_work_rain_mm=10,raw_wet_minutes=120)
        a=reference_grades(f,SPEC,.5);b=reference_grades(f,SPEC);c=reference_grades(f,SPEC,2)
        self.assertTrue(all(x>=y>=z for x,y,z in zip(a,b,c)))

    def test_multiclass_error_counts_severity(self):
        actual=np.array([0,1,2,3]);pred=np.array([0,0,2,1])
        m,cm=ordinal_metrics(actual,pred)
        self.assertEqual(m['exact_grade_accuracy'],.5)
        self.assertEqual(cm[3][1],1)

    def test_empty_stage_metrics_undefined(self):
        m=binary_metrics(np.array([False,False]),np.array([False,False]))
        self.assertIsNone(m['recall']);self.assertIsNone(m['precision']);self.assertIsNone(m['f1'])

    def test_measurement_formula_matches_scalar(self):
        t=np.array([[20.,30.,35.]]);h=np.array([[0.,50.,100.]])
        expected=[apparent_temperature(float(x),float(y)) for x,y in zip(t[0],h[0])]
        self.assertTrue(np.allclose(apparent_matrix(t,h)[0],expected,atol=1e-10,rtol=0))

    def test_raw_window_missing_and_mountain_wind(self):
        with tempfile.TemporaryDirectory() as tmp:
            p=Path(tmp)/'weather.csv'
            with p.open('w',newline='',encoding='utf-8') as stream:
                w=csv.writer(stream);w.writerow(['station_code','observed_at','temperature_c','humidity_pct','wind_mps','rain_10min_mm'])
                for d,n in [('2024-01-01',54),('2024-01-02',53)]:
                    for i in range(n):
                        minute=490+10*i
                        w.writerow(['s',f'{d} {minute//60:02}:{minute%60:02}:00',20,50,14,1])
            targets={('s',d):dict(is_mountain=True,period='validation') for d in ['2024-01-01','2024-01-02']}
            features,excluded,audit=aggregate_exposure(p,targets,SPEC)
            self.assertEqual(len(features),1);self.assertEqual(len(excluded),1)
            self.assertEqual(features[0]['wind_advisory_minutes'],0)
            self.assertEqual(features[0]['raw_max_3h_rain_mm'],18)
            self.assertEqual(features[0]['raw_work_rain_mm'],54)
            self.assertEqual(excluded[0]['observed_intervals'],53)


if __name__=='__main__':unittest.main()
