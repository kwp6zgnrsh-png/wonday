import unittest
from evaluate_final_design import binary_metrics,ordinal_metrics,predict


class FinalEvaluationTests(unittest.TestCase):
    def test_confusion_counts_and_metrics(self):
        r=binary_metrics([True,False,True],[True,True,False])
        self.assertEqual([r[k] for k in ['tp','fp','fn','tn']],[1,1,1,0])
        self.assertEqual([r[k] for k in ['precision','recall','f1']],[.5,.5,.5])

    def test_zero_prediction_precision_is_undefined(self):
        r=binary_metrics([True,False],[False,False])
        self.assertIsNone(r['precision']);self.assertEqual(r['recall'],0);self.assertEqual(r['f1'],0)

    def test_macro_stage_and_binary_f1_are_distinct(self):
        result,cm=ordinal_metrics([0,1,2,3],[0,0,0,0])
        self.assertEqual(result['macro_grade_f1'],.1)
        self.assertEqual(binary_metrics([False,True,True,True],[False]*4)['f1'],0)
        self.assertEqual(sum(map(sum,cm)),4)

    def test_equal_three_mean_dilutes_isolated_heat(self):
        scores=dict(S_R=0,S_W=0,S_H=100,S_AI1=0,S_AI2=100)
        table=dict(R1=dict(S_R=.635,S_W=.265,S_AI1=.1),R2=dict(S_H=.9,S_AI2=.1))
        config=dict(R1=[61.1,66.4,73],R2=[88,93.3,98.7])
        baseline={'A_rain_only':{'work_rain_mm':[28,43,69]},'B_unified':{'cuts':[46,49,53]},'C_unified_ECOD':{'cuts':[48,51,55]}}
        p,_,_=predict(scores,0,table,config,baseline)
        self.assertEqual(p['D_equal_three'],0)
        self.assertEqual(p['B_unified'],2)
        self.assertEqual(p['B_split'],3);self.assertEqual(p['C_split_ECOD'],3)
        baseline['D_equal_three']={'cuts':[30,33,34]}
        p,_,_=predict(scores,0,table,config,baseline)
        self.assertEqual(p['D_equal_three'],2)
        self.assertEqual(p['D_equal_three_fixed_cut'],0)

    def test_evaluation_lengths_must_match(self):
        with self.assertRaises(ValueError):binary_metrics([True],[])


if __name__=='__main__':unittest.main()
