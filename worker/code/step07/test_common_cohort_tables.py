from collections import defaultdict
from decimal import Decimal
import unittest
from build_common_cohort_tables import earliest_valid_days, select_stations
from common import read
from price_ten_year_contracts import HERE, money


class CommonCohortTests(unittest.TestCase):
    def test_workdays_chosen_by_date_not_payment(self):
        rows=[{'work_date':'2020-01-03','payment':999},
              {'work_date':'2020-01-01','payment':0},
              {'work_date':'2020-01-02','payment':0}]
        self.assertEqual([r['work_date'] for r in earliest_valid_days(rows,2)],['2020-01-01','2020-01-02'])
        with self.assertRaises(ValueError):earliest_valid_days(rows,20)

    def test_single_short_month_excludes_station_for_entire_period(self):
        data=defaultdict(list)
        for s in ['a','b']:
            for m in range(1,13):data[s,2020,m]=list(range(20))
        data['b',2020,12]=list(range(19))
        self.assertEqual(select_stations(data,['b','a'],2020,2020),['a'])

    def test_published_mean_and_max_share_identical_contracts(self):
        folder=HERE.parents[1]/'docs/step07/results'
        if not (folder/'common_cohort_contract_tables.csv').exists():
            self.skipTest('Run common-cohort report to validate published aggregates')
        contracts=read(folder/'common_cohort_contracts.csv')
        for row in read(folder/'common_cohort_contract_tables.csv'):
            selected=[c for c in contracts if c['work_group']==row['work_group'] and c['start_month']==row['start_month']]
            amounts=[int(c['potential_payout_krw']) for c in selected]
            self.assertEqual(len(amounts),int(row['contract_samples']))
            self.assertEqual(money(Decimal(sum(amounts))/len(amounts)),int(row['mean_potential_payout_krw']))
            self.assertEqual(max(amounts),int(row['max_potential_payout_krw']))
            self.assertEqual(len({c['station_code'] for c in selected}),12)


if __name__=='__main__':unittest.main()
