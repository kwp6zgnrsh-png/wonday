"""python -m worker.app [--request file.json | --check]"""
import argparse
import json
import logging
import os
from pathlib import Path
import signal
import threading

from .assessment import Assessment, Rejected, parse_json, response
from .consumer import DeliveryHandler
from .store import ResponseStore

HERE = Path(__file__).resolve().parent


def declare(channel, topology):
    for item in topology['exchanges']:
        channel.exchange_declare(**item)
    for item in topology['queues']:
        channel.queue_declare(queue=item['name'],durable=True,arguments=item.get('arguments',{}))
        channel.queue_bind(queue=item['name'],exchange=item['exchange'],routing_key=item['routing_key'])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--request',type=Path,help='Calculate one JSON file without a broker or response store')
    parser.add_argument('--check',action='store_true',help='Verify local model assets only, not broker readiness')
    args = parser.parse_args()
    logging.basicConfig(level=os.getenv('LOG_LEVEL','INFO'),format='%(asctime)s %(levelname)s %(message)s')
    assessment = Assessment(mapping_path=os.getenv('WORK_GROUP_MAPPING_FILE'))
    if args.check:
        print(json.dumps(assessment.version_reference(),ensure_ascii=False))
        return
    if args.request:
        try:
            result = assessment.assess(parse_json(args.request.read_bytes()))
        except Rejected as exc:
            result = response({},'REJECTED',exc.code)
        print(json.dumps(result,ensure_ascii=False,indent=2,allow_nan=False))
        return
    import pika
    # Explicit v1.3.2 API; do not silently upgrade to a different adapter major.
    topology = json.loads((HERE/'transport.json').read_text())
    store = ResponseStore(os.getenv('WORKER_STATE_PATH','worker/data/worker_state/rabbitmq_score_responses.sqlite3'))
    stop = threading.Event()
    for sig in (signal.SIGTERM,signal.SIGINT):
        signal.signal(sig,lambda *_:stop.set())
    delay = 1
    try:
        while not stop.is_set():
            connection = None
            try:
                parameters = pika.ConnectionParameters(
                    host=os.getenv('RABBITMQ_HOST','127.0.0.1'),
                    port=int(os.getenv('RABBITMQ_PORT','5672')),
                    virtual_host=os.getenv('RABBITMQ_VHOST','/'),
                    credentials=pika.PlainCredentials(os.getenv('RABBITMQ_USER','wonday'),os.environ['RABBITMQ_PASSWORD']),
                    heartbeat=60,blocked_connection_timeout=30,socket_timeout=10,stack_timeout=20)
                connection = pika.BlockingConnection(parameters)
                channel = connection.channel()
                declare(channel,topology)
                channel.confirm_delivery()
                channel.basic_qos(prefetch_count=1)
                channel.basic_consume(queue=topology['request_queue'],auto_ack=False,
                    on_message_callback=DeliveryHandler(assessment,store,topology,pika.BasicProperties))
                logging.info('Weather scoring worker ready; queue=%s',topology['request_queue'])
                while not stop.is_set():
                    connection.process_data_events(time_limit=1)
                    delay = 1
            except (pika.exceptions.AMQPConnectionError,OSError,RuntimeError):
                logging.error('Broker connection/processing interrupted; reconnecting in %ss',delay)
            except (pika.exceptions.AMQPChannelError,KeyError,ValueError):
                # Bad credentials, topology conflicts and configuration errors need
                # an operator fix; do not reconnect forever against a bad config.
                logging.error('Worker configuration/channel error',exc_info=True)
                raise
            finally:
                if connection is not None and connection.is_open:
                    connection.close()
            if not stop.is_set():
                stop.wait(delay)
                delay = min(delay*2,30)
    finally:
        store.close()


if __name__ == '__main__':
    main()
