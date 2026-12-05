import copy
from datetime import datetime, timedelta
import json
from pathlib import Path
import subprocess
import sys
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import Mock

from worker.app.assessment import Assessment, Rejected, parse_json, payload_hash, SCHEMA
from worker.app.consumer import DeliveryHandler
from worker.app.store import ResponseStore


def request(reason='HEAT',group='OPEN_FIELD_HARVEST'):
    day = '2026-07-15'
    start = datetime(2026,7,15,8,10) if reason == 'HEAT' else datetime(2026,7,14,8)
    observations = []
    for i in range(54 if reason == 'HEAT' else 199):
        stamp = start+timedelta(minutes=i*10)
        item = dict(stn_Cd='486803A001',date=stamp.isoformat()+'+09:00')
        if reason == 'HEAT': item.update(temp=40,hum=70)
        else: item.update(wind=15,rn=(stamp.hour*6+stamp.minute//10)*1.5)
        observations.append(item)
    result = dict(schema_version=SCHEMA,request_id='example-'+reason,claim_case_id=123,
        station_code='486803A001',cancellation_reason=reason,
        work=dict(work_date=day,work_start='08:00',work_end='17:00',timezone='Asia/Seoul',work_group_id=group),
        observations=observations)
    if reason != 'HEAT':result['official_daily_rainfall']=[dict(station_code='486803A001',
        observation_date='2026-07-14',daily_rain_mm=216,data_status='VALID')]
    return result


class AssessmentTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls): cls.engine = Assessment()

    def test_all_six_groups_and_reasons_use_only_selected_model_and_current_weights(self):
        for group in self.engine.loaded['weights']:
            for reason in ('RAIN','WIND','HEAT'):
                with self.subTest(group=group,reason=reason):
                    result=self.engine.assess(request(reason,group));target='R2' if reason=='HEAT' else 'R1'
                    self.assertEqual(result['status'],'CALCULATED')
                    self.assertEqual(result['target_index'],target)
                    self.assertGreater(result['score'],0)
                    ws=self.engine.loaded['weights'][group][target]
                    expected=round(sum(result['component_scores'][k]*v for k,v in ws.items()),6)
                    self.assertAlmostEqual(result['score'],expected,places=6)
                    self.assertEqual(set(result['component_scores']),set(ws))

    def test_json_matches_existing_csv_pipeline_for_each_reason(self):
        import csv
        from worker.app.assessment import CODE
        sys.path.insert(0,str(CODE/'pipeline'))
        from run_weather_pipeline import run,RAW_COLUMNS
        for reason in ('RAIN','HEAT'):
            r=request(reason);expected=self.engine.assess(r)
            with tempfile.TemporaryDirectory() as name:
                folder=Path(name)
                raw=[]
                for item in r['observations']:
                    raw.append(dict(station_code=r['station_code'],**{'날짜':item['date'][:19].replace('T',' '),
                        '기온( ℃ )':item.get('temp',''),'습도( % )':item.get('hum',''),
                        '풍속( m/s )':item.get('wind',''),'강수량( mm )':item.get('rn','')}))
                def write(path,rows):
                    with path.open('w',newline='') as f:
                        w=csv.DictWriter(f,fieldnames=list(rows[0]));w.writeheader();w.writerows(rows)
                write(folder/'raw.csv',raw)
                write(folder/'work.csv',[dict(contract_id='test',station_code=r['station_code'],
                    work_date=r['work']['work_date'],work_group=r['work']['work_group_id'],daily_wage=120000,
                    cancellation_reason='HEAT' if reason=='HEAT' else 'RAIN_WIND')])
                official=None
                if reason=='RAIN':
                    official=folder/'daily.csv';daily=dict(r['official_daily_rainfall'][0]);daily['data_status']='valid';write(official,[daily])
                run([folder/'raw.csv'],folder/'work.csv',folder/'out',official_daily=official)
                with (folder/'out/predictions.csv').open(encoding='utf-8-sig') as f: actual=next(csv.DictReader(f))
                self.assertEqual(float(actual[expected['target_index']]),expected['score'])

    def test_missing_intervals_and_null_values_pending_not_zero(self):
        for reason in ('HEAT','RAIN'):
            r=request(reason);r['observations'].pop(20)
            result=self.engine.assess(r);self.assertEqual(result['status'],'PENDING');self.assertIsNone(result['score'])
        r=request();r['observations'][0]['temp']=None
        self.assertEqual(self.engine.assess(r)['status'],'PENDING')

    def test_midnight_reset_requires_official_evidence(self):
        r=request('RAIN');r.pop('official_daily_rainfall')
        self.assertEqual(self.engine.assess(r)['status'],'PENDING')
        restored=request('RAIN')
        self.assertEqual(self.engine.assess(restored)['status'],'CALCULATED')

    def test_zero_values_are_valid_and_can_calculate_zero(self):
        r=request()
        for p in r['observations']:p.update(temp=20,hum=50)
        self.assertEqual(self.engine.assess(r)['status'],'CALCULATED')
        r=request('RAIN')
        for p in r['observations']:p.update(wind=0,rn=0)
        r['official_daily_rainfall'][0]['daily_rain_mm']=0
        self.assertEqual(self.engine.assess(r)['status'],'CALCULATED')

    def test_bad_input_rejected(self):
        changes=[('humidity',lambda r:r['observations'][0].update(hum=101)),
          ('negative rain',lambda r:r['observations'][0].update(rn=-1)),
          ('wrong type',lambda r:r['observations'][0].update(temp='40')),
          ('bool',lambda r:r['observations'][0].update(temp=True)),
          ('time',lambda r:r['observations'][0].update(date='2026-07-15T08:11:00+09:00')),
          ('date',lambda r:r['work'].update(work_date='2026-02-30')),
          ('station',lambda r:r['observations'][0].update(stn_Cd='OTHER')),
          ('group',lambda r:r['work'].update(work_group_id='UNKNOWN')),
          ('group type',lambda r:r['work'].update(work_group_id=[])),
          ('window',lambda r:r['work'].update(work_end='18:00')),
          ('version',lambda r:r.update(model_reference={'weights_sha256':'different'})),
          ('reason',lambda r:r.update(cancellation_reason='OTHER')),
          ('target',lambda r:r.update(target_index='R1'))]
        for label,change in changes:
            with self.subTest(label=label):
                r=request('RAIN' if label=='negative rain' else 'HEAT');change(r)
                self.assertEqual(self.engine.assess(r)['status'],'REJECTED')

    def test_duplicate_conflicts_and_timezone_normalization(self):
        r=request();r['observations'].append(dict(r['observations'][0]))
        self.assertEqual(self.engine.assess(r)['status'],'CALCULATED')
        r['observations'][-1]['temp']=39
        self.assertEqual(self.engine.assess(r)['reason'],'CONFLICTING_DUPLICATE_OBSERVATION')
        r=request();a=self.engine.assess(r)
        r['observations'][0]['date']='2026-07-14T23:10:00Z'
        self.assertEqual(a,self.engine.assess(r))

    def test_mapping_is_never_guessed(self):
        r=request();r['work'].update(agreedCropCode='EXAMPLE',agreedWorkTypeCode='0058')
        self.assertEqual(self.engine.assess(r)['reason'],'WORK_GROUP_UNRESOLVED')
        with tempfile.TemporaryDirectory() as name:
            p=Path(name)/'mapping.json'
            p.write_text(json.dumps(dict(version='test',pairs=[dict(agreedCropCode='EXAMPLE',
                agreedWorkTypeCode='0058',work_group_id='OPEN_FIELD_HARVEST')])))
            engine=Assessment(loaded=self.engine.loaded,mapping_path=p)
            self.assertEqual(engine.assess(r)['status'],'CALCULATED')
            r['work']['work_group_id']='FACILITY_HARVEST'
            self.assertEqual(engine.assess(r)['reason'],'WORK_GROUP_MISMATCH')

    def test_strict_json(self):
        for body in ('{','[]','{"x":1,"x":2}','{"x":NaN}'):
            with self.subTest(body=body),self.assertRaises(Rejected):parse_json(body)

    def test_cli_loads_assets_and_scores_without_pika(self):
        with tempfile.TemporaryDirectory() as name:
            p=Path(name)/'request.json';p.write_text(json.dumps(request()))
            process=subprocess.run([sys.executable,'-m','worker.app','--request',str(p)],capture_output=True,text=True)
            self.assertEqual(process.returncode,0,process.stderr)
            self.assertEqual(json.loads(process.stdout)['status'],'CALCULATED')


class DeliveryTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.path=Path(self.temp.name)/'state.sqlite3'
        self.store=ResponseStore(self.path);self.engine=Mock()
        self.engine.assess.side_effect=lambda r:dict(request_id=r['request_id'],claim_case_id=123,
            target_index='R2',score=92,status='CALCULATED',reason=None)
        self.top=json.loads(Path('worker/app/transport.json').read_text())
        self.handler=DeliveryHandler(self.engine,self.store,self.top,SimpleNamespace)
        self.channel=Mock();self.channel.basic_publish.return_value=True
        self.method=SimpleNamespace(delivery_tag=7)
        self.props=SimpleNamespace(message_id='example-HEAT',correlation_id='example-HEAT',headers={})
        self.body=json.dumps(request()).encode()

    def tearDown(self):self.store.close();self.temp.cleanup()

    def deliver(self):self.handler(self.channel,self.method,self.props,self.body)

    def test_result_publish_before_ack_and_same_request_replays_after_restart(self):
        self.deliver();self.assertEqual([c[0] for c in self.channel.mock_calls],['basic_publish','basic_ack'])
        self.store.close();self.store=ResponseStore(self.path);self.handler.store=self.store
        self.deliver();self.assertEqual(self.engine.assess.call_count,1)

    def test_reused_id_with_different_contents_rejected(self):
        self.deliver();r=request();r['claim_case_id']=456;self.body=json.dumps(r).encode();self.deliver()
        output=json.loads(self.channel.basic_publish.call_args.kwargs['body'])
        self.assertEqual(output['reason'],'REQUEST_ID_REUSED');self.assertEqual(self.engine.assess.call_count,1)

    def test_publish_failure_never_acks_and_persisted_result_can_replay(self):
        self.channel.basic_publish.side_effect=RuntimeError('publication failed')
        with self.assertRaises(RuntimeError):self.deliver()
        self.channel.basic_ack.assert_not_called()
        self.channel.basic_publish.side_effect=None;self.deliver()
        self.assertEqual(self.engine.assess.call_count,1)

    def test_internal_failure_retry_then_failed_and_dlq(self):
        self.engine.assess.side_effect=RuntimeError('calculation')
        with self.assertLogs('worker.app.consumer',level='ERROR'):self.deliver()
        call=self.channel.basic_publish.call_args.kwargs
        self.assertEqual(call['routing_key'],'assessment.request.retry.5s.v1')
        self.assertEqual(call['properties'].headers['x-attempt'],2)
        self.props.headers={'x-attempt':3};self.channel.reset_mock()
        with self.assertLogs('worker.app.consumer',level='ERROR'):self.deliver()
        calls=self.channel.basic_publish.call_args_list
        self.assertEqual(calls[0].kwargs['routing_key'],'request.dead.v1')
        self.assertEqual(json.loads(calls[1].kwargs['body'])['status'],'FAILED')

    def test_unidentified_malformed_json_goes_to_dlq_and_identified_gets_rejected(self):
        self.body=b'{';self.props.message_id=None;self.deliver()
        self.assertEqual(self.channel.basic_publish.call_args.kwargs['routing_key'],'request.dead.v1')
        self.props.message_id='bad-json';self.deliver()
        self.assertEqual(json.loads(self.channel.basic_publish.call_args.kwargs['body'])['reason'],'INVALID_JSON')

    def test_transport_id_mismatch_rejected_without_calculation(self):
        self.props.correlation_id='wrong';self.deliver();self.engine.assess.assert_not_called()
        self.assertEqual(json.loads(self.channel.basic_publish.call_args.kwargs['body'])['reason'],'AMQP_ID_MISMATCH')


if __name__ == '__main__':unittest.main()
