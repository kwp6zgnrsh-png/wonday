package com.wonday.farm.change.validation;

import com.wonday.farm.change.dto.WorkChangeReasonRequest;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.exception.WorkCancellationException;
import com.wonday.farm.change.exception.WorkChangeReasonException;

public final class WorkChangeReasonInput {
    private WorkChangeReasonInput() {}

    // ID와 sourceVersion은 양수인 정수의 문자열만 받는다. 숫자 JSON의 강제 변환은 허용하지 않는다.
    public static long id(String value) { return positive(value); }

    public static Input request(WorkChangeReasonRequest request) {
        if (request == null) throw WorkChangeReasonException.invalid();
        long version = positive(request.expectedSourceVersion());
        WorkChange.Reason reason;
        WorkChange.WeatherReason weather;
        try {
            if (request.reasonCode() == null) throw WorkChangeReasonException.invalid();
            reason = WorkChange.Reason.valueOf(request.reasonCode());
            weather = request.weatherReasonCode() == null ? null
                : WorkChange.WeatherReason.valueOf(request.weatherReasonCode());
        } catch (IllegalArgumentException exception) {
            throw WorkChangeReasonException.invalid();
        }
        if ((reason == WorkChange.Reason.WEATHER) != (weather != null)) {
            throw WorkChangeReasonException.invalid();
        }
        try {
            // 기존 취소와 동일한 공백·빈 값·500 코드 포인트 검사를 재사용한다.
            var validated = CancellationInput.reason(reason, weather, request.reasonDetail());
            return new Input(version, validated.reason(), validated.weather(), validated.detail());
        } catch (WorkCancellationException exception) {
            throw new WorkChangeReasonException(exception.status(), exception.code(), exception.getMessage());
        }
    }

    private static long positive(String value) {
        try {
            if (value == null || !value.matches("[1-9][0-9]{0,18}")) throw WorkChangeReasonException.invalid();
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw WorkChangeReasonException.invalid();
        }
    }

    public record Input(long expectedVersion, WorkChange.Reason reason, WorkChange.WeatherReason weather, String detail) {}
}
