package com.wonday.farm.work.validation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import com.wonday.farm.work.dto.RecruitmentCloseRequest;
import com.wonday.farm.work.exception.RecruitmentCloseException;

public final class RecruitmentCloseInput {
    private static final Pattern UUID_V4 = Pattern.compile(
        "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}");
    private RecruitmentCloseInput() {}
    public static long id(String value) {
        try {
            if (value == null || !value.matches("[1-9][0-9]{0,18}")) throw RecruitmentCloseException.invalid();
            return Long.parseLong(value);
        } catch (NumberFormatException exception) { throw RecruitmentCloseException.invalid(); }
    }
    public static String requestKey(String key) {
        if (key == null || !UUID_V4.matcher(key).matches()) throw RecruitmentCloseException.invalid();
        return key.toLowerCase(Locale.ROOT);
    }
    public static String version(RecruitmentCloseRequest request) {
        if (request == null || request.expectedTargetsVersion() == null
                || !request.expectedTargetsVersion().matches("[0-9a-fA-F]{64}")) throw RecruitmentCloseException.invalid();
        return request.expectedTargetsVersion().toLowerCase(Locale.ROOT);
    }
    public static String fingerprint(long postingId, long scheduleId, String expected) {
        var value = new StringBuilder();
        part(value, "recruitment-close-request-v1"); part(value, postingId); part(value, scheduleId); part(value, expected);
        return hash(value);
    }
    // 값에 구분 문자가 있어도 충돌하지 않도록 길이를 함께 기록한다.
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
}
