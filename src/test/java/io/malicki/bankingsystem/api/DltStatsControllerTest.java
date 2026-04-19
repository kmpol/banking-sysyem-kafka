package io.malicki.bankingsystem.api;

import io.malicki.bankingsystem.kafka.consumer.DltMonitorConsumer;
import io.malicki.bankingsystem.kafka.errorhandling.DeadLetterTopicService;
import io.malicki.bankingsystem.kafka.errorhandling.ErrorCategory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DltStatsControllerTest {

    @Mock
    private DltMonitorConsumer dltMonitorConsumer;

    @Mock
    private DeadLetterTopicService dltService;

    @InjectMocks
    private DltStatsController controller;

    @Test
    void getStats_emptyCounters_returnsZeroTotalAndEmptyMaps() {
        when(dltService.getDltMessageCount()).thenReturn(0L);
        when(dltMonitorConsumer.getDltCountByTopic()).thenReturn(new ConcurrentHashMap<>());
        when(dltMonitorConsumer.getDltCountByCategory()).thenReturn(new ConcurrentHashMap<>());

        Map<String, Object> stats = controller.getStats();

        assertThat(stats).containsEntry("totalSentToDlt", 0L);
        assertThat((Map<?, ?>) stats.get("byTopic")).isEmpty();
        assertThat((Map<?, ?>) stats.get("byCategory")).isEmpty();
    }

    @Test
    void getStats_populatedCounters_aggregatesByTopicAndCategory() {
        when(dltService.getDltMessageCount()).thenReturn(7L);
        Map<String, AtomicLong> byTopic = new ConcurrentHashMap<>();
        byTopic.put("transfer-validation", new AtomicLong(5));
        byTopic.put("transfer-execution", new AtomicLong(2));
        when(dltMonitorConsumer.getDltCountByTopic()).thenReturn(byTopic);
        Map<ErrorCategory, AtomicLong> byCategory = new ConcurrentHashMap<>();
        byCategory.put(ErrorCategory.BUSINESS_VALIDATION, new AtomicLong(4));
        byCategory.put(ErrorCategory.TECHNICAL_TRANSIENT, new AtomicLong(3));
        when(dltMonitorConsumer.getDltCountByCategory()).thenReturn(byCategory);

        Map<String, Object> stats = controller.getStats();

        assertThat(stats).containsEntry("totalSentToDlt", 7L);
        @SuppressWarnings("unchecked")
        Map<String, Long> topicStats = (Map<String, Long>) stats.get("byTopic");
        assertThat(topicStats).containsEntry("transfer-validation", 5L);
        assertThat(topicStats).containsEntry("transfer-execution", 2L);
        @SuppressWarnings("unchecked")
        Map<String, Long> categoryStats = (Map<String, Long>) stats.get("byCategory");
        assertThat(categoryStats).containsEntry("BUSINESS_VALIDATION", 4L);
        assertThat(categoryStats).containsEntry("TECHNICAL_TRANSIENT", 3L);
    }

    @Test
    void getHealth_belowThreshold_returnsHealthy() {
        when(dltService.getDltMessageCount()).thenReturn(50L);

        Map<String, Object> health = controller.getHealth();

        assertThat(health).containsEntry("status", "HEALTHY");
        assertThat(health).containsEntry("totalDltMessages", 50L);
        assertThat(health).containsEntry("threshold", 100);
        assertThat(health).doesNotContainKey("alert");
    }

    @Test
    void getHealth_atThreshold_returnsWarningWithAlert() {
        when(dltService.getDltMessageCount()).thenReturn(100L);

        Map<String, Object> health = controller.getHealth();

        assertThat(health).containsEntry("status", "WARNING");
        assertThat(health).containsKey("alert");
    }

    @Test
    void getHealth_aboveThreshold_returnsWarning() {
        when(dltService.getDltMessageCount()).thenReturn(250L);

        Map<String, Object> health = controller.getHealth();

        assertThat(health).containsEntry("status", "WARNING");
        assertThat(health).containsEntry("totalDltMessages", 250L);
    }

    @Test
    void getStats_zeroWithEmptyCategoryMaps_returnsEmptyCategory() {
        when(dltService.getDltMessageCount()).thenReturn(0L);
        when(dltMonitorConsumer.getDltCountByTopic()).thenReturn(Collections.emptyMap());
        when(dltMonitorConsumer.getDltCountByCategory()).thenReturn(Collections.emptyMap());

        Map<String, Object> stats = controller.getStats();

        assertThat((Map<?, ?>) stats.get("byCategory")).isEmpty();
    }
}
