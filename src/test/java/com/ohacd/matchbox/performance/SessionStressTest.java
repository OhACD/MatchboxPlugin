package com.ohacd.matchbox.performance;

import com.ohacd.matchbox.api.ApiGameSession;
import com.ohacd.matchbox.api.MatchboxAPI;
import com.ohacd.matchbox.api.SessionCreationResult;
import com.ohacd.matchbox.utils.MockBukkitFactory;
import com.ohacd.matchbox.utils.TestPluginFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Stress tests for multiple active sessions, created and managed on the primary server thread.
 */
public class SessionStressTest {

    @BeforeEach
    void setUp() {
        TestPluginFactory.setUpMockPlugin();
    }

    @AfterEach
    void tearDown() {
        try {
            endAllSessions();
        } finally {
            TestPluginFactory.tearDownMockPlugin();
        }
    }

    @Test
    @DisplayName("Should keep 10 sessions active at once")
    void shouldHandleTenConcurrentSessions() {
        int sessionCount = 10;
        for (int i = 0; i < sessionCount; i++) {
            SessionCreationResult result = startSession("stress-session-" + i, 3);
            assertThat(result.isSuccess()).as("session %d: %s", i, result.getErrorMessage()).isTrue();
        }

        assertThat(MatchboxAPI.getAllSessions()).hasSize(sessionCount);
        for (int i = 0; i < sessionCount; i++) {
            assertThat(MatchboxAPI.getSession("stress-session-" + i)).isPresent();
        }
    }

    @Test
    @DisplayName("Should keep 50 sessions active at once with performance monitoring")
    void shouldHandleFiftyConcurrentSessionsWithPerformanceMonitoring() throws IOException {
        PerformanceMetricsCollector metrics = new PerformanceMetricsCollector("50 Active Sessions Test");
        int sessionCount = 50;
        int successCount = 0;
        for (int i = 0; i < sessionCount; i++) {
            long start = System.nanoTime();
            SessionCreationResult result = startSession("perf-session-" + i, 2);
            long durationNanos = System.nanoTime() - start;
            long durationMillis = durationNanos / 1_000_000;
            if (result.isSuccess()) {
                metrics.recordSuccess("Session Creation", durationMillis);
                successCount++;
                // CI's performance-regression-check parses this line.
                System.out.printf(Locale.ROOT, "Session %d created in %.3fms%n", i, durationNanos / 1_000_000.0);
            } else {
                metrics.recordFailure("Session Creation", durationMillis);
                System.out.println("Session " + i + " failed: " + result.getErrorMessage());
            }
        }

        metrics.printReport();
        metrics.saveReportToFile(Path.of("build/reports/performance/session-stress-test-" +
                                        System.currentTimeMillis() + ".txt"));

        assertThat(metrics.getSuccessRate()).isGreaterThanOrEqualTo(90.0);
        assertThat(MatchboxAPI.getAllSessions()).hasSize(successCount);
    }

    @ParameterizedTest
    @ValueSource(ints = {5, 10, 25, 100})
    @DisplayName("Should handle varying numbers of active sessions")
    void shouldHandleVaryingNumbersOfConcurrentSessions(int sessionCount) {
        int successCount = startSessions("var-stress", sessionCount, 2);
        double successRate = (double) successCount / sessionCount;
        System.out.println("Session count: " + sessionCount + ", Success rate: " + successRate * 100 + "%");

        assertThat(successRate).isGreaterThan(0.8);
        assertThat(MatchboxAPI.getAllSessions()).hasSize(successCount);
    }

    @Test
    @DisplayName("Should repeatedly create and clean up batches of sessions")
    void shouldHandleSessionCreationAndImmediateCleanupStress() {
        int iterations = 20;
        int concurrentSessions = 5;
        for (int iteration = 0; iteration < iterations; iteration++) {
            assertThat(startSessions("cleanup-stress", concurrentSessions, 2)).isEqualTo(concurrentSessions);
            endAllSessions();
            assertThat(MatchboxAPI.getAllSessions()).isEmpty();
        }
    }

    @Test
    @DisplayName("Should sample session creation performance up to 200 active sessions")
    void shouldHandleMaximumConcurrentSessionCreationLimit() {
        int maxConcurrentToTest = 200;
        int stepSize = 25;
        for (int sessionCount = stepSize; sessionCount <= maxConcurrentToTest; sessionCount += stepSize) {
            long startTime = System.nanoTime();
            int successCount = startSessions("limit-test", sessionCount, 1);
            long durationMs = (System.nanoTime() - startTime) / 1_000_000;
            double successRate = (double) successCount / sessionCount;

            System.out.println("Results for " + sessionCount + " active sessions:");
            System.out.println("- Success: " + successCount);
            System.out.println("- Failures: " + (sessionCount - successCount));
            System.out.println("- Success rate: " + successRate * 100 + "%");
            System.out.println("- Total time: " + durationMs + "ms");
            System.out.println("- Avg time per session: " + (durationMs / (double) sessionCount) + "ms");

            assertThat(MatchboxAPI.getAllSessions()).hasSize(successCount);
            endAllSessions();
            if (successRate < 0.5) {
                System.out.println("Detected performance degradation at " + successRate * 100 + "%");
                break;
            }
        }
    }

    private SessionCreationResult startSession(String sessionName, int playerCount) {
        return MatchboxAPI.createSessionBuilder(sessionName)
            .withPlayers(MockBukkitFactory.createMockPlayers(playerCount))
            .withSpawnPoints(MockBukkitFactory.createMockLocation())
            .startWithResult();
    }

    private int startSessions(String prefix, int count, int playerCount) {
        int successes = 0;
        for (int i = 0; i < count; i++) {
            SessionCreationResult result = startSession(prefix + "-" + i, playerCount);
            if (result.isSuccess()) {
                successes++;
            } else {
                System.out.println("Session " + prefix + "-" + i + " failed: " + result.getErrorMessage());
            }
        }
        return successes;
    }

    private void endAllSessions() {
        for (String sessionName : MatchboxAPI.getAllSessions().stream().map(ApiGameSession::getName).toList()) {
            assertThat(MatchboxAPI.endSession(sessionName)).as("end session %s", sessionName).isTrue();
        }
    }
}
