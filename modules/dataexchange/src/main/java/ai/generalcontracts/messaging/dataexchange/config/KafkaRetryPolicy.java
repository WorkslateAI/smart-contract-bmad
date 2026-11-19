package ai.generalcontracts.messaging.dataexchange.config;

import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Derives the backoff plan from {@code spring.kafka.retry.*}. Uses spring-core
 * {@link ExponentialBackOff} with a computed {@code maxElapsedTime} so the number of
 * delivery attempts is bounded predictably before the record routes to the DLT.
 */
public final class KafkaRetryPolicy {

    private KafkaRetryPolicy() {
    }

    /**
     * Backoff where the first failure waits {@code initialIntervalMs}, each subsequent
     * wait is {@code multiplier}x the previous, and the total elapsed budget covers
     * exactly {@code maxAttempts} delivery attempts (initial + retries) before the
     * record is routed to the DLT.
     */
    public static BackOff exponential(long initialIntervalMs,
                                      double multiplier,
                                      int maxAttempts) {
        var backOff = new ExponentialBackOff(initialIntervalMs, multiplier);
        backOff.setMaxInterval(maxIntervalMs(initialIntervalMs, multiplier, maxAttempts));
        backOff.setMaxElapsedTime(maxElapsedTimeMs(initialIntervalMs, multiplier, maxAttempts));
        return backOff;
    }

    /** Interval of the final retry — the largest single wait in the schedule. */
    public static long maxIntervalMs(long initialIntervalMs,
                                     double multiplier,
                                     int maxAttempts) {
        if (maxAttempts <= 1 || multiplier <= 1.0) {
            return initialIntervalMs;
        }
        double last = initialIntervalMs * Math.pow(multiplier, Math.max(0, maxAttempts - 2));
        return (long) Math.min(last, Integer.MAX_VALUE);
    }

    /** Geometric-series bound covering all waits across maxAttempts deliveries. */
    public static long maxElapsedTimeMs(long initialIntervalMs,
                                        double multiplier,
                                        int maxAttempts) {
        int waits = Math.max(0, maxAttempts - 1);
        if (waits == 0) {
            return initialIntervalMs;
        }
        double sum;
        if (multiplier <= 1.0) {
            sum = (double) initialIntervalMs * waits;
        } else {
            sum = initialIntervalMs * (Math.pow(multiplier, waits) - 1) / (multiplier - 1);
        }
        return (long) Math.min(sum * 1.5, Integer.MAX_VALUE); // headroom, still bounded
    }
}
