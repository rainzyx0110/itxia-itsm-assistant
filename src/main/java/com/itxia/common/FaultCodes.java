package com.itxia.common;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** The same allowlist governs OCR extraction and exact Wiki lookup. */
public final class FaultCodes {
    private FaultCodes() {}

    private static final Pattern ERROR_CODE = Pattern.compile(
            "(?i)\\b0x\\h*[0-9a-f]{4,8}\\b|\\bERR_[A-Z][A-Z0-9_]{3,63}\\b"
                    + "|\\b(?:IRQL_NOT_LESS_OR_EQUAL|PAGE_FAULT_IN_NONPAGED_AREA|KERNEL_SECURITY_CHECK_FAILURE|INACCESSIBLE_BOOT_DEVICE|CRITICAL_PROCESS_DIED|SYSTEM_SERVICE_EXCEPTION)\\b");

    public static Optional<String> exact(String query) {
        return ERROR_CODE.matcher(query).matches() ? Optional.of(normalize(query)) : Optional.empty();
    }

    public static List<String> extract(String text) {
        return ERROR_CODE.matcher(text).results().map(match -> normalize(match.group()))
                .distinct().limit(5).toList();
    }

    private static String normalize(String value) {
        String upper = value.replaceAll("\\h+", "").toUpperCase(Locale.ROOT);
        return upper.startsWith("0X") ? "0x" + upper.substring(2) : upper;
    }
}
