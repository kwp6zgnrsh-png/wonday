"""Opt-in smoke test against an ISOLATED RabbitMQ broker, never production queues.

Run inside the worker image with this file and examples mounted read-only.
RABBITMQ_SMOKE_TEST=1 is required. The caller owns broker/container cleanup.
"""
import copy
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time

sys.path.insert(0,str(Path.cwd()))
import pika
from worker.app.__main__ import declare
from worker.app.assessment import Assessment


def main():
    if os.getenv('RABBITMQ_SMOKE_TEST') != '1':
        raise SystemExit('Use an isolated broker and set RABBITMQ_SMOKE_TEST=1')
    parameters = pika.ConnectionParameters(host=os.environ['RABBITMQ_HOST'],
        credentials=pika.PlainCredentials(os.environ['RABBITMQ_USER'],os.environ['RABBITMQ_PASSWORD']))
    for attempt in range(60):
        try:
            connection=pika.BlockingConnection(parameters)
            break
        except pika.exceptions.AMQPConnectionError:
            time.sleep(1)
    else:raise RuntimeError('Isolated broker not ready')
    channel=connection.channel()
    topology=json.loads(Path('worker/app/transport.json').read_text())
    declare(channel,topology);channel.confirm_delivery()
    examples=Path(os.getenv('SMOKE_EXAMPLES','/checks/examples'))
    expected=Assessment()
    logs=tempfile.TemporaryFile(mode='w+t')
    child=None
    with tempfile.TemporaryDirectory() as state:
        env=dict(os.environ,WORKER_STATE_PATH=str(Path(state)/'responses.sqlite3'))
        def start(failing=False):
            if not failing:return subprocess.Popen([sys.executable,'-m','worker.app'],env=env,stdout=logs,stderr=logs)
            script=('from worker.app.assessment import Assessment; '
                'Assessment.assess=lambda self,r: (_ for _ in ()).throw(RuntimeError("injected smoke failure")); '
                'from worker.app.__main__ import main; main()')
            return subprocess.Popen([sys.executable,'-c',script],env=env,stdout=logs,stderr=logs)
        def stop():
            child.terminate()
            try:child.wait(timeout=10)
            except subprocess.TimeoutExpired:child.kill();child.wait()
        def send(r):
            channel.basic_publish(exchange='wonday.weather.assessment',routing_key='assessment.request.v1',
                body=json.dumps(r).encode(),mandatory=True,properties=pika.BasicProperties(
                delivery_mode=2,content_type='application/json',message_id=r['request_id'],correlation_id=r['request_id']))
        def receive(request_id,timeout=15):
            deadline=time.monotonic()+timeout
            while time.monotonic()<deadline:
                method,props,body=channel.basic_get('wonday.weather.assessment.result.v1',auto_ack=False)
                if method:
                    result=json.loads(body)
                    assert result['request_id']==request_id,result
                    assert props.correlation_id==request_id
                    channel.basic_ack(method.delivery_tag)
                    return result
                if child.poll() is not None:
                    logs.seek(0);raise RuntimeError(logs.read())
                connection.sleep(.1)
            logs.seek(0);raise RuntimeError('No result: '+logs.read())
        try:
            child=start()
            count=0
            for group in expected.loaded['weights']:
                for reason in ('RAIN','WIND','HEAT'):
                    r=json.loads((examples/('request_r2.json' if reason=='HEAT' else 'request_r1.json')).read_text())
                    r['request_id']=f'smoke-{group}-{reason}'
                    r['work']['work_group_id']=group;r['cancellation_reason']=reason
                    send(r);actual=receive(r['request_id']);assert actual==expected.assess(r),(actual,expected.assess(r))
                    count+=1
            print(f'PASS real AMQP: {count} work-group/reason combinations',flush=True)
            r=json.loads((examples/'request_r2.json').read_text());r['request_id']='smoke-replay'
            send(r);original=receive(r['request_id']);stop();child=start()
            send(r);assert receive(r['request_id'])==original
            changed=copy.deepcopy(r);changed['claim_case_id']=999
            send(changed);assert receive(r['request_id'])['reason']=='REQUEST_ID_REUSED'
            pending=copy.deepcopy(r);pending['request_id']='smoke-missing';pending['observations'].pop()
            send(pending);result=receive(pending['request_id'])
            assert result['status']=='PENDING' and result['score'] is None
            rejected=copy.deepcopy(r);rejected['request_id']='smoke-invalid';rejected['observations'][0]['hum']=101
            send(rejected);assert receive(rejected['request_id'])['status']=='REJECTED'
            print('PASS real AMQP: process restart replay, ID conflict, pending, rejected',flush=True)
            stop();child=start(failing=True)
            failed=copy.deepcopy(r);failed['request_id']='smoke-failed'
            send(failed);result=receive(failed['request_id'],timeout=50)
            assert result['status']=='FAILED' and result['score'] is None
            method,_,body=channel.basic_get('wonday.weather.assessment.request.dlq.v1',auto_ack=True)
            assert method and json.loads(body)['request_id']==failed['request_id']
            print('PASS real AMQP: 5s/30s retry, final FAILED and DLQ',flush=True)
        finally:
            if child is not None and child.poll() is None:stop()
            connection.close();logs.close()


if __name__=='__main__':main()
