package com.wonday.farm.change.validation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import com.wonday.farm.change.dto.WorkCancellationAllRequest;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.exception.WorkCancellationException;
import com.wonday.farm.change.exception.WorkCancellationAllException;

public final class WorkCancellationAllInput {
    private static final Pattern UUID_V4 = Pattern.compile(
        "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}");
    private WorkCancellationAllInput() {}

    public static long id(String value) {
        try {
            if (value == null || !value.matches("[1-9][0-9]{0,18}")) throw WorkCancellationAllException.invalid();
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw WorkCancellationAllException.invalid();
        }
    }

    public static String requestKey(String value) {
        if (value == null || !UUID_V4.matcher(value).matches()) throw WorkCancellationAllException.invalid();
        return value.toLowerCase(Locale.ROOT);
    }

    public static Input request(WorkCancellationAllRequest request) {
        if (request == null || request.expectedTargetsVersion() == null
                || !request.expectedTargetsVersion().matches("[0-9a-fA-F]{64}") || request.reasonCode() == null) {
            throw WorkCancellationAllException.invalid();
        }
        WorkChange.Reason reason;
        WorkChange.WeatherReason weather;
        try {
            reason = WorkChange.Reason.valueOf(request.reasonCode());
            weather = request.weatherReasonCode() == null ? null : WorkChange.WeatherReason.valueOf(request.weatherReasonCode());
        } catch (IllegalArgumentException exception) {
            throw WorkCancellationAllException.invalid();
        }
        if ((reason == WorkChange.Reason.WEATHER) != (weather != null)) throw WorkCancellationAllException.invalid();
        try {
            var validated = CancellationInput.reason(reason, weather, request.reasonDetail());
            return new Input(request.expectedTargetsVersion().toLowerCase(Locale.ROOT),
                validated.reason(), validated.weather(), validated.detail());
        } catch (WorkCancellationException exception) {
            throw new WorkCancellationAllException(exception.status(), exception.code(), exception.getMessage());
        }
    }

    public static String fingerprint(long postingId, long scheduleId, Input input) {
        var value = new StringBuilder();
        part(value, postingId); part(value, scheduleId); part(value, input.expectedTargetsVersion());
        part(value, input.reason()); part(value, input.weather()); part(value, input.detail());
        return hash(value);
    }

    // 설명에 구분 문자가 있어도 다른 요청과 충돌하지 않도록 길이를 함께 기록한다.
    public static void part(StringBuilder output, Object value) {
        if (value == null) { output.append("-1:"); return; }
        String text = value.toString();
        output.append(text.length()).append(':').append(text);
    }

    public static String hash(StringBuilder value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    public record Input(String expectedTargetsVersion, WorkChange.Reason reason,
        WorkChange.WeatherReason weather, String detail) {}
}
