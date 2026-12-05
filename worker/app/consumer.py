"""AMQP callback. Publisher confirms and mandatory routing precede each ACK."""
import json
import logging

from .assessment import Rejected, parse_json, response, text

LOG = logging.getLogger(__name__)


class DeliveryHandler:
    def __init__(self, assessment, store, topology, properties_factory):
        self.assessment, self.store = assessment, store
        self.topology, self.properties_factory = topology, properties_factory

    def publish(self, channel, route, body, request_id, attempt=1, result=False):
        properties = self.properties_factory(content_type='application/json', content_encoding='utf-8',
            delivery_mode=2, message_id=request_id+':result:v1' if result else request_id,
            correlation_id=request_id, type='weather.score.result.v1' if result else 'weather.score.request.v1',
            headers={'x-attempt':attempt,'schema_version':'weather-score.v1'})
        # BlockingChannel in confirm mode raises on broker nack / mandatory return.
        accepted = channel.basic_publish(exchange=route['exchange'],routing_key=route['routing_key'],
                                         body=body,properties=properties,mandatory=True)
        if accepted is False:
            raise RuntimeError('Broker did not confirm message publication')

    def result(self, channel, method, result):
        body = json.dumps(result,ensure_ascii=False,allow_nan=False).encode()
        self.publish(channel,self.topology['result'],body,result['request_id'],result=True)
        channel.basic_ack(delivery_tag=method.delivery_tag)

    def dead(self, channel, method, body, request_id):
        self.publish(channel,self.topology['dead'],body,request_id)
        channel.basic_ack(delivery_tag=method.delivery_tag)

    def __call__(self, channel, method, properties, body):
        # An exception escaping this callback closes the connection in main, leaving
        # the original delivery unacknowledged. Never blindly requeue in a tight loop.
        try:
            request = parse_json(body)
        except Rejected as exc:
            if text(getattr(properties,'message_id',None)):
                result = response({'request_id':properties.message_id},'REJECTED',exc.code)
                self.result(channel,method,result)
            else:
                self.dead(channel,method,body,'unparseable')
            return
        request_id = request.get('request_id')
        if not text(request_id) or len(request_id) > 200:
            self.dead(channel,method,body,'unidentified')
            return
        for name in ('message_id','correlation_id'):
            if getattr(properties,name,None) not in (None,request_id):
                self.result(channel,method,response(request,'REJECTED','AMQP_ID_MISMATCH'))
                return
        headers = getattr(properties,'headers',None) or {}
        attempt = headers.get('x-attempt',1)
        if type(attempt) is not int or not 1 <= attempt <= 3:
            self.result(channel,method,response(request,'REJECTED','INVALID_ATTEMPT'))
            return
        try:
            result = self.store.process(request,self.assessment.assess)
        except Exception:
            LOG.exception('Calculation/storage failed; attempt=%s',attempt)
            if attempt < 3:
                self.publish(channel,self.topology['retry'][attempt-1],body,request_id,attempt+1)
                channel.basic_ack(delivery_tag=method.delivery_tag)
            else:
                # FAILED is not a weather score or an insurance rejection. Keep the
                # request in DLQ for investigation after sending the failure result.
                result = self.store.process(request,lambda r:response(r,'FAILED','INTERNAL_ERROR'))
                self.publish(channel,self.topology['dead'],body,request_id)
                self.result(channel,method,result)
            return
        self.result(channel,method,result)
