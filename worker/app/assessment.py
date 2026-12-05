"""Validate the confirmed short-field message and reuse frozen scoring functions."""

from datetime import date, datetime, time, timedelta
import hashlib
import json
import math
from pathlib import Path
import re
import sys
from zoneinfo import ZoneInfo

CODE = Path(__file__).resolve().parents[1] / 'code'
sys.path.insert(0, str(CODE / 'pipeline'))
from run_weather_pipeline import points_from_rows, prepare_features, resources, predict_records

KST = ZoneInfo('Asia/Seoul')
REASONS = {'RAIN': ('RAIN_WIND', 'R1'), 'WIND': ('RAIN_WIND', 'R1'),
           'RAIN_WIND': ('RAIN_WIND', 'R1'), 'HEAT': ('HEAT', 'R2')}
SCHEMA = 'weather-score.v1'


class Rejected(ValueError):
    def __init__(self, code):
        super().__init__(code)
        self.code = code


def require(condition, code):
    if not condition:
        raise Rejected(code)


def text(value):
    return isinstance(value, str) and bool(value.strip())


def parse_json(body):
    def pairs(items):
        obj = {}
        for key, value in items:
            require(key not in obj, 'DUPLICATE_JSON_KEY')
            obj[key] = value
        return obj
    try:
        result = json.loads(body, object_pairs_hook=pairs,
                            parse_constant=lambda _: (_ for _ in ()).throw(Rejected('INVALID_NUMBER')))
    except (ValueError, UnicodeError, TypeError, RecursionError) as exc:
        if isinstance(exc, Rejected):
            raise
        raise Rejected('INVALID_JSON') from None
    require(isinstance(result, dict), 'INVALID_JSON_OBJECT')
    return result


def payload_hash(request):
    encoded = json.dumps(request, ensure_ascii=False, sort_keys=True, separators=(',', ':'), allow_nan=False)
    return hashlib.sha256(encoded.encode()).hexdigest()


def response(request, status, reason, target=None, score=None):
    if target is None:
        selected = request.get('cancellation_reason',request.get('weather_reason_code'))
        if isinstance(selected,str) and selected in REASONS:
            target = REASONS[selected][1]
    return dict(request_id=request.get('request_id') if text(request.get('request_id')) else None,
                claim_case_id=request.get('claim_case_id') if type(request.get('claim_case_id')) is int else None,
                target_index=target, score=score, status=status, reason=reason)


def stamp(value):
    require(text(value), 'INVALID_TIMESTAMP')
    try:
        result = datetime.fromisoformat(value.replace('Z', '+00:00'))
        if result.tzinfo is not None:
            result = result.astimezone(KST).replace(tzinfo=None)
    except ValueError:
        raise Rejected('INVALID_TIMESTAMP') from None
    require(not result.second and not result.microsecond and result.minute % 10 == 0,
            'INVALID_TEN_MINUTE_TIMESTAMP')
    return result


def sensor(value, lower=None, upper=None):
    if value is None:
        return None
    require(type(value) in (int, float), 'INVALID_OBSERVATION_TYPE')
    try:
        require(math.isfinite(value), 'INVALID_OBSERVATION_VALUE')
    except OverflowError:
        raise Rejected('INVALID_OBSERVATION_VALUE') from None
    require((lower is None or value >= lower) and (upper is None or value <= upper),
            'INVALID_OBSERVATION_VALUE')
    return float(value)


class Assessment:
    def __init__(self, loaded=None, mapping_path=None):
        self.loaded = loaded if loaded is not None else resources()
        self.mapping = None
        if mapping_path:
            self.mapping = json.loads(Path(mapping_path).read_text(encoding='utf-8'))
            require(text(self.mapping.get('version')) and isinstance(self.mapping.get('pairs'), list),
                    'INVALID_MAPPING_CONFIG')
            seen = set()
            for row in self.mapping['pairs']:
                key = (row.get('agreedCropCode'), row.get('agreedWorkTypeCode'))
                require(all(text(x) for x in key) and key not in seen and
                        row.get('work_group_id') in self.loaded['weights'], 'INVALID_MAPPING_CONFIG')
                seen.add(key)

    def assess(self, request):
        target = None
        try:
            work, target, reason, day = self.validate(request)
            observations, daily = self.observations(request, target, day)
            points = points_from_rows(observations, request['station_code'], 'rda', daily)
            features = prepare_features(points, request['station_code'], day, self.loaded, daily)
            result = predict_records([features], work['work_group_id'], loaded=self.loaded,
                                     cancellation_reason=reason)[0]
            value = result[target]
            missing = [column for column in self.loaded['models']['AI1' if target == 'R1' else 'AI2']['columns']
                       if features.get(column) is None]
            held = features.get(('AI1' if target == 'R1' else 'AI2') + '_hold_reason')
            output = response(request, 'CALCULATED' if value is not None else 'PENDING',
                              None if value is not None else 'INSUFFICIENT_WEATHER', target, value)
            output.update(component_scores={k: result[k] for k in
                          (['S_R', 'S_W', 'S_AI1'] if target == 'R1' else ['S_H', 'S_AI2'])},
                          data_quality=dict(missing_features=missing, hold_reason=held or None,
                          work_expected_intervals=54,
                          work_rain_valid_intervals=features['work_rain_interval_count'],
                          prior_rain_valid_intervals=features['prior_rain_interval_count'],
                          work_wind_valid_intervals=features['work_wind_interval_count'],
                          work_temperature_valid_intervals=features['work_temperature_interval_count']
                            if 'work_temperature_interval_count' in features else sum(p.temperature is not None for s,p in points.items()
                              if datetime.combine(day,time(8)) < s <= datetime.combine(day,time(17))),
                          work_humidity_valid_intervals=sum(p.humidity is not None for s,p in points.items()
                              if datetime.combine(day,time(8)) < s <= datetime.combine(day,time(17))),
                          work_heat_valid_intervals=features['work_heat_interval_count']),
                          model_reference=self.version_reference())
            return output
        except Rejected as exc:
            return response(request, 'REJECTED', exc.code, target)

    def version_reference(self):
        return dict(algorithm=self.loaded['manifest']['algorithm'],
                    model_manifest_sha256=self.loaded['model_manifest_sha256'],
                    weights_sha256=self.loaded['policy']['weights_sha256'],
                    threshold_reference_version=self.loaded['policy']['rule_version'],
                    decision_policy_version=self.loaded['decision_policy']['decision_policy_version'])

    def validate(self, request):
        require(text(request.get('request_id')) and len(request['request_id']) <= 200, 'INVALID_REQUEST_ID')
        require(type(request.get('claim_case_id')) is int and request['claim_case_id'] > 0, 'INVALID_CLAIM_CASE_ID')
        require(request.get('schema_version', SCHEMA) == SCHEMA, 'SCHEMA_VERSION_MISMATCH')
        require(text(request.get('station_code')), 'INVALID_STATION_CODE')
        work = request.get('work')
        require(isinstance(work, dict), 'INVALID_WORK')
        reason = request.get('cancellation_reason')
        if 'weather_reason_code' in request:
            require(reason is None or reason == request['weather_reason_code'], 'REASON_MISMATCH')
            reason = request['weather_reason_code']
        require(isinstance(reason, str) and reason in REASONS, 'UNSUPPORTED_CANCELLATION_REASON')
        reason, target = REASONS[reason]
        require(request.get('target_index', target) == target, 'TARGET_INDEX_MISMATCH')
        require(work.get('timezone') == 'Asia/Seoul', 'UNSUPPORTED_TIMEZONE')
        try:
            require(text(work.get('work_date')) and bool(re.fullmatch(r'\d{4}-\d{2}-\d{2}',work['work_date'])), 'INVALID_WORK_DATE')
            day = date.fromisoformat(work['work_date'])
        except ValueError as exc:
            if isinstance(exc, Rejected): raise
            raise Rejected('INVALID_WORK_DATE') from None
        for key, expected in [('work_start',time(8)), ('work_end',time(17))]:
            value = work.get(key)
            require(text(value), 'MISSING_WORK_TIME')
            actual = stamp(f'{day}T{value}' if re.fullmatch(r'\d{2}:\d{2}',value) else value)
            require(actual == datetime.combine(day, expected), 'UNSUPPORTED_WORK_WINDOW')
        require(type(work.get('is_mountain',False)) is bool and not work.get('is_mountain',False),
                'UNSUPPORTED_MOUNTAIN_SETTING')
        require(text(work.get('work_group_id')) and work['work_group_id'] in self.loaded['weights'],
                'UNSUPPORTED_WORK_GROUP')
        crop, job = work.get('agreedCropCode'), work.get('agreedWorkTypeCode')
        if crop is not None or job is not None:
            require(text(crop) and text(job) and self.mapping is not None, 'WORK_GROUP_UNRESOLVED')
            expected = next((r['work_group_id'] for r in self.mapping['pairs']
                             if (r['agreedCropCode'],r['agreedWorkTypeCode']) == (crop,job)),None)
            require(expected is not None, 'WORK_GROUP_UNRESOLVED')
            require(expected == work['work_group_id'], 'WORK_GROUP_MISMATCH')
        reference = request.get('model_reference', {})
        require(isinstance(reference,dict), 'INVALID_MODEL_REFERENCE')
        actual = self.version_reference()
        require(all(k in actual and actual[k] == v for k,v in reference.items()), 'MODEL_POLICY_VERSION_MISMATCH')
        return work, target, reason, day

    def observations(self, request, target, day):
        items = request.get('observations')
        require(isinstance(items,list) and len(items) <= 1000, 'INVALID_OBSERVATIONS')
        start, end = datetime.combine(day,time(8)), datetime.combine(day,time(17))
        first = start - timedelta(days=1) if target == 'R1' else start + timedelta(minutes=10)
        rows = {}
        for item in items:
            require(isinstance(item,dict), 'INVALID_OBSERVATION')
            require(item.get('stn_Cd',request['station_code']) == request['station_code'], 'STATION_MISMATCH')
            when = stamp(item.get('date'))
            require(first <= when <= end, 'OBSERVATION_OUTSIDE_WINDOW')
            row = dict(station_code=request['station_code'],observed_at=when.isoformat(sep=' '),
                       temperature_c=sensor(item.get('temp')) if target == 'R2' else None,
                       humidity_pct=sensor(item.get('hum'),0,100) if target == 'R2' else None,
                       wind_mps=sensor(item.get('wind'),0) if target == 'R1' else None,
                       daily_cumulative_rain_mm=sensor(item.get('rn'),0) if target == 'R1' else None,
                       rain_10min_mm=None,gust_mps=None)
            require(when not in rows or rows[when] == row, 'CONFLICTING_DUPLICATE_OBSERVATION')
            rows[when] = row
        daily = {}
        official = request.get('official_daily_rainfall',[])
        require(isinstance(official,list), 'INVALID_OFFICIAL_RAINFALL')
        for item in official:
            require(isinstance(item,dict) and item.get('station_code') == request['station_code'], 'INVALID_OFFICIAL_RAINFALL')
            require(item.get('observation_date') == (day-timedelta(days=1)).isoformat(), 'INVALID_OFFICIAL_RAINFALL_DATE')
            key = (request['station_code'],item['observation_date'])
            require(key not in daily, 'DUPLICATE_OFFICIAL_RAINFALL')
            require(item.get('data_status') in ('VALID','valid'), 'INVALID_OFFICIAL_RAINFALL')
            amount = sensor(item.get('daily_rain_mm'),0)
            require(amount is not None, 'INVALID_OFFICIAL_RAINFALL')
            daily[key] = dict(value=amount,status='valid',queries='message')
        return list(rows.values()), daily
