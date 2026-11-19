package ai.generalcontracts.messaging.dataexchange.config;

import org.junit.jupiter.api.Test;
import org.springframework.util.backoff.ExponentialBackOff;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaRetryPolicyTest {

    @Test
    void producesExponentialIntervals() {
        var backOff = (ExponentialBackOff) KafkaRetryPolicy.exponential(100, 2.0, 4);
        var execution = backOff.start();
        assertThat(execution.nextBackOff()).isEqualTo(100);
        assertThat(execution.nextBackOff()).isEqualTo(200);
        assertThat(execution.nextBackOff()).isEqualTo(400);
    }

    @Test
    void capsMaxIntervalToLastWait() {
        assertThat(KafkaRetryPolicy.maxIntervalMs(1000, 2.0, 5)).isEqualTo(8000);
        assertThat(KafkaRetryPolicy.maxIntervalMs(500, 1.0, 5)).isEqualTo(500);
    }

    @Test
    void boundsElapsedTimeByGeometricSeries() {
        // waits: 1000 + 2000 + 4000 + 8000 = 15000 → *1.5 = 22500
        assertThat(KafkaRetryPolicy.maxElapsedTimeMs(1000, 2.0, 5)).isEqualTo(22500);
        // multiplier 1: 4 waits of 500 → 2000*1.5 = 3000
        assertThat(KafkaRetryPolicy.maxElapsedTimeMs(500, 1.0, 5)).isEqualTo(3000);
    }
}
