package com.ohacd.matchbox.game.session;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class SessionManagerTest {

    @Test
    void shouldKeepOnlyOneSessionWhenTheSameNameIsCreatedSimultaneously() throws Exception {
        SessionManager manager = new SessionManager();
        CyclicBarrier start = new CyclicBarrier(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return manager.createSession("Arena");
            });
            var second = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return manager.createSession("ARENA");
            });

            GameSession firstResult = first.get(5, TimeUnit.SECONDS);
            GameSession secondResult = second.get(5, TimeUnit.SECONDS);
            GameSession winner = manager.getSession("arena");
            assertThat(winner).isNotNull();
            if (firstResult == null) {
                assertThat(secondResult).isSameAs(winner);
            } else {
                assertThat(firstResult).isSameAs(winner);
                assertThat(secondResult).isNull();
            }
        }
    }
}
