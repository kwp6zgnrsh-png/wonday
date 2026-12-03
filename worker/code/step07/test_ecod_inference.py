import copy
import json
import tempfile
from pathlib import Path
import unittest
import numpy as np
from common import load_ecod_snapshot,load_snapshot,read
from ecod_inference import REFERENCE,anomaly,load_models,score
from score_ecod_weather import predict_legacy_records as predict_records,resources


class FrozenECODTests(unittest.TestCase):
    def test_tail_floor_and_tie_percentiles(self):
        features=np.arange(4,dtype=float).reshape(-1,1)
        native=anomaly(features,features,np.array([1]))
        model=dict(sorted_features=features,skew_sign=np.array([1]),anomaly_reference=np.sort(native))
        np.testing.assert_allclose(score(np.array([[1.],[100.]]),model),[50.,100.])

    def test_queries_do_not_change_cdf_or_other_predictions(self):
        models,_=load_models();model=models['AI1']
        sample=np.array([[0.,0.,5.,0.,0.]])
        original=model['sorted_features'].copy()
        a=score(sample,model)
        b=score(np.concatenate([sample,[[1000.,1000.,100.,540.,540.]]]),model)
        np.testing.assert_array_equal(a,b[:1])
        np.testing.assert_array_equal(model['sorted_features'],original)

    def test_new_input_path_reproduces_all_historical_physical_and_ai_scores(self):
        source=read(REFERENCE/'ecod_query_features.csv.gz')
        expected,_=load_ecod_snapshot(REFERENCE/'evaluation_inputs.csv.gz',REFERENCE/'input_manifest.json')
        calculated=predict_records(source,'OPEN_FIELD_HARVEST',cancellation=True)
        for field in ['S_R','S_W','S_H','S_AI1','S_AI2']:
            np.testing.assert_allclose([r[field] for r in calculated],[float(r[field]) for r in expected],atol=1e-8,rtol=0)
        from common import weighted
        for r,pred in zip(expected,calculated):
            s={k:float(r[k]) for k in ['S_R','S_W','S_H','S_AI1','S_AI2']}
            r1=weighted(s,{'S_R':.635,'S_W':.265,'S_AI1':.1})
            r2=weighted(s,{'S_H':.9,'S_AI2':.1})
            grade=max(sum(r1>=c for c in [61.1,66.4,73]),sum(r2>=c for c in [88,93.3,98.7]))
            self.assertEqual(pred['claim_amount_krw'],[0,28460,56920,99610][grade])

    def test_input_snapshot_scores_are_recomputed_ecod(self):
        rows,manifest=load_ecod_snapshot(REFERENCE/'evaluation_inputs.csv.gz',REFERENCE/'input_manifest.json')
        features=read(REFERENCE/'ecod_query_features.csv.gz');models,_=load_models()
        # Complete replay: catches an IF array merely relabelled as ECOD.
        for name,model in models.items():
            values=np.array([[float(r[c]) for c in model['columns']] for r in features])
            calculated=score(values,model)
            np.testing.assert_allclose(calculated,[float(r['S_'+name]) for r in rows],atol=1e-12,rtol=0)

    def test_if_snapshot_is_rejected_even_with_valid_checksum(self):
        from test_common import FrozenInputTests
        with tempfile.TemporaryDirectory() as folder:
            p,m=FrozenInputTests().fixture(Path(folder))
            with self.assertRaisesRegex(ValueError,'require verified ECOD'):load_ecod_snapshot(p,m)


class NewWeatherTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.loaded=resources()
        rows=read(REFERENCE/'ecod_query_features.csv.gz')
        basis=read(REFERENCE/'weather_evaluation_basis.csv.gz')
        cls.row={**rows[0],**{k:basis[0][k] for k in ['S_W','S_H']},'rain_full_score':'false'}

    def test_new_date_uses_frozen_model_and_unconfirmed_is_pending(self):
        row=dict(self.row,work_date='2026-12-01')
        before=copy.deepcopy(self.loaded['models'])
        result=predict_records([row],'OPEN_FIELD_HARVEST',loaded=self.loaded)[0]
        self.assertEqual(result['claim_status'],'pending')
        self.assertEqual(result['claim_reason'],'cancellation_unconfirmed')
        self.assertIsNotNone(result['R1']);self.assertIsNotNone(result['R2'])
        for n in before:np.testing.assert_array_equal(before[n]['sorted_features'],self.loaded['models'][n]['sorted_features'])

    def test_missing_and_quality_hold_are_not_zero_risk(self):
        row=dict(self.row,work_rain_mm='')
        result=predict_records([row],'OPEN_FIELD_HARVEST',cancellation=True,loaded=self.loaded)[0]
        self.assertIsNone(result['R1']);self.assertEqual(result['claim_reason'],'missing_weather')
        row=dict(self.row,AI1_model_eligible='False')
        result=predict_records([row],'OPEN_FIELD_HARVEST',cancellation=True,loaded=self.loaded)[0]
        self.assertIsNone(result['S_AI1']);self.assertEqual(result['claim_status'],'pending')
        row=dict(self.row);row.pop('AI2_model_eligible')
        result=predict_records([row],'OPEN_FIELD_HARVEST',cancellation=True,loaded=self.loaded)[0]
        self.assertIsNone(result['S_AI2']);self.assertEqual(result['claim_status'],'pending')

    def test_no_cancellation_does_not_pay_and_wrong_window_rejected(self):
        result=predict_records([self.row],'OPEN_FIELD_HARVEST',cancellation=False,loaded=self.loaded)[0]
        self.assertEqual(result['claim_amount_krw'],0)
        with self.assertRaisesRegex(ValueError,'08:00-17:00'):
            predict_records([dict(self.row,work_start='09:00')],'OPEN_FIELD_HARVEST',loaded=self.loaded)

    def test_duplicate_station_date_rejected(self):
        with self.assertRaisesRegex(ValueError,'Duplicate'):
            predict_records([self.row,self.row],'OPEN_FIELD_HARVEST',loaded=self.loaded)


if __name__=='__main__':unittest.main()
