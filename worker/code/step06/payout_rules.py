"""Experimental payout candidates. Missing weather is pending, never zero risk."""

from decimal import Decimal, ROUND_HALF_UP
import math

RATES = (0.3, 0.6, 1.0)
SELECTED_POLICY_VERSION = 'reason_selected_index_20_40_70_v1'


def target_for_reason(reason):
    try:
        return {'RAIN_WIND': 'R1', 'HEAT': 'R2'}[reason]
    except (KeyError, TypeError):
        raise ValueError('cancellation_reason must be RAIN_WIND or HEAT; never infer it from weather') from None


def selected_weather_rate(rule, target_index, value):
    """Only the employer-selected index can trigger a payment."""
    if target_index not in ('R1', 'R2'):
        raise ValueError('target_index must be R1 or R2')
    validate_thresholds(rule[target_index])
    rates = tuple(rule['rates'])
    if rates != (.2, .4, .7):
        raise ValueError('Selected-index policy requires fixed 20/40/70 percent rates')
    value = score_value(value)
    if value is None:
        return None
    return next((rates[i] for i in range(2, -1, -1) if value >= rule[target_index][i]), 0.)


def evaluate_selected_claim(rule, target_index, value, cancellation_confirmed, daily_wage):
    if type(daily_wage) not in (int, float) or not math.isfinite(daily_wage) or daily_wage <= 0:
        raise ValueError('Contractual daily wage must be positive and finite')
    if cancellation_confirmed is not None and type(cancellation_confirmed) is not bool:
        raise ValueError('Cancellation confirmation must be True, False or None')
    rate = selected_weather_rate(rule, target_index, value)
    if cancellation_confirmed is None:
        return dict(status='pending', reason='cancellation_unconfirmed', rate=None, amount_krw=None)
    if cancellation_confirmed is False:
        return dict(status='not_payable', reason='no_cancellation', rate=0., amount_krw=0)
    if rate is None:
        return dict(status='pending', reason='missing_weather', rate=None, amount_krw=None)
    amount = int((Decimal(str(daily_wage)) * Decimal(str(rate))).quantize(Decimal('1'), rounding=ROUND_HALF_UP))
    return dict(status='payable' if rate else 'not_payable',
        reason='conditions_met' if rate else 'weather_below_threshold', rate=rate, amount_krw=amount)


def validate_thresholds(thresholds):
    if len(thresholds) != 3 or any(
        type(x) not in (int, float) or not math.isfinite(x) or not 0 <= x <= 100
        for x in thresholds
    ) or not thresholds[0] < thresholds[1] < thresholds[2]:
        raise ValueError("Expected three strictly increasing thresholds in [0, 100]")


def score_value(value):
    if value is None or value == "":
        return None
    if type(value) is bool:
        raise ValueError("A boolean is not a risk score")
    number = float(value)
    if not math.isfinite(number) or not 0 <= number <= 100:
        raise ValueError("Risk score must be finite and in [0, 100]")
    return number


def weather_rate(rule, r1, r2, scheme="graded"):
    """Highest matching tier across both indices; return None for missing data."""
    if scheme not in ("graded", "full"):
        raise ValueError("Unsupported payout scheme")
    validate_thresholds(rule["R1"])
    validate_thresholds(rule["R2"])
    values = (score_value(r1), score_value(r2))
    if None in values:
        return None
    if scheme == "full":
        return float(values[0] >= rule["R1"][0] or values[1] >= rule["R2"][0])
    rates = tuple(rule.get("rates", RATES))
    if len(rates) != 3 or any(type(rate) not in (int, float) or not math.isfinite(rate)
                              or not 0 < rate <= 1 for rate in rates) or not rates[0] < rates[1] < rates[2]:
        raise ValueError("Expected three strictly increasing payout rates in (0, 1]")
    return max((rate for i, rate in enumerate(rates)
                if values[0] >= rule["R1"][i] or values[1] >= rule["R2"][i]), default=0.0)


def evaluate_claim(rule, r1, r2, cancellation_confirmed, daily_wage, scheme="graded"):
    """Pure calculation only. Authentication, contract lookup and payment are external."""
    if type(daily_wage) not in (int, float) or not math.isfinite(daily_wage) or daily_wage <= 0:
        raise ValueError("Contractual daily wage must be positive and finite")
    if cancellation_confirmed is not None and type(cancellation_confirmed) is not bool:
        raise ValueError("Cancellation confirmation must be True, False or None")
    if cancellation_confirmed is None:
        return {"status": "pending", "reason": "cancellation_unconfirmed", "rate": None, "amount_krw": None}
    if cancellation_confirmed is False:
        return {"status": "not_payable", "reason": "no_cancellation", "rate": 0.0, "amount_krw": 0}
    rate = weather_rate(rule, r1, r2, scheme)
    if rate is None:
        return {"status": "pending", "reason": "missing_weather", "rate": None, "amount_krw": None}
    amount = int((Decimal(str(daily_wage)) * Decimal(str(rate))).quantize(Decimal("1"), rounding=ROUND_HALF_UP))
    return {"status": "payable" if rate else "not_payable",
            "reason": "conditions_met" if rate else "weather_below_threshold",
            "rate": rate, "amount_krw": amount}
