package com.semiinsight.dashboard;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import com.semiinsight.common.error.ApiException;

/**
 * An inclusive [from, to] range of UTC dates; either end may be open (null).
 * Construction rejects from &gt; to, so an invalid range can never reach the service.
 */
public record DateRange(LocalDate from, LocalDate to) {

    public static final DateRange UNBOUNDED = new DateRange(null, null);

    public DateRange {
        if (from != null && to != null && from.isAfter(to)) {
            throw ApiException.invalidDateRange(from, to);
        }
    }

    /** Inclusive lower bound as a UTC instant, or null if open. */
    public OffsetDateTime startInclusive() {
        return from == null ? null : from.atStartOfDay().atOffset(ZoneOffset.UTC);
    }

    /** Exclusive upper bound (start of the day after {@code to}), or null if open. */
    public OffsetDateTime endExclusive() {
        return to == null ? null : to.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);
    }
}
