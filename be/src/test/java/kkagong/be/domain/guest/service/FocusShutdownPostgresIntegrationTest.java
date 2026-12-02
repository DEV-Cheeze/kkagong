package kkagong.be.domain.guest.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import kkagong.be.BeApplication;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.timer.entity.TimerDurations;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.entity.TimerState.Phase;
import kkagong.be.domain.timer.entity.TimerState.Status;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@EnabledIfEnvironmentVariable(named = "FOCUS_SHUTDOWN_POSTGRES_URL", matches = ".+")
class FocusShutdownPostgresIntegrationTest {

  private static final Instant STARTED_AT = Instant.parse("2026-12-02T00:00:00Z");
  private static final Instant SHUTDOWN_AT = STARTED_AT.plusSeconds(80);
  private static final LocalDate FOCUS_DATE = LocalDate.of(2026, 12, 2);

  @Test
  @DisplayName("Spring 컨텍스트 정상 종료 시 미정산 20초까지 PostgreSQL에 저장한다")
  void normalShutdownPersistsFinalSettlement() {
    String schema = "focus_shutdown_" + UUID.randomUUID().toString().replace("-", "");
    String baseUrl = System.getenv("FOCUS_SHUTDOWN_POSTGRES_URL");
    String jdbcUrl = baseUrl + (baseUrl.contains("?") ? "&" : "?") + "currentSchema=" + schema;
    String username = System.getenv("FOCUS_SHUTDOWN_POSTGRES_USER");
    String password = System.getenv("FOCUS_SHUTDOWN_POSTGRES_PASSWORD");
    JdbcTemplate database = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl, username, password));

    try {
      Long guestId;
      try (var context = new SpringApplicationBuilder(BeApplication.class, FixedClockConfig.class)
          .run("--server.address=127.0.0.1", "--server.port=0",
              "--spring.datasource.url=" + jdbcUrl,
              "--spring.datasource.username=" + username,
              "--spring.datasource.password=" + password,
              "--spring.flyway.enabled=true", "--spring.flyway.schemas=" + schema,
              "--spring.jpa.hibernate.ddl-auto=validate", "--spring.jpa.show-sql=false")) {
        Guest guest = Guest.create(null, "종료 테스트", null);
        guest.assignToken("a".repeat(64));
        guestId = context.getBean(GuestRepository.class).saveAndFlush(guest).getGuestId();

        TimerDurations durations = new TimerDurations(25, 5, 15);
        TimerState ready = new TimerState(null, Phase.FOCUS, Status.READY,
            durations.durationMs(Phase.FOCUS), null, null, null, durations, 0);
        context.getBean(InMemoryTimerStore.class)
            .update(guestId, ignored -> ready.start(UUID.randomUUID(), STARTED_AT));
        context.getBean(FocusSettlementService.class).settle(guestId, STARTED_AT.plusSeconds(60));

        assertThat(context.getBean(InMemoryVisitStore.class)
            .findDailyFocusByKey(new DailyFocusId(guestId, FOCUS_DATE))).isEqualTo(60_000L);
        assertThat(database.queryForObject("SELECT count(*) FROM daily_focus", Long.class)).isZero();
      }

      // 종료된 컨텍스트와 별도인 JDBC 연결에서 커밋된 누적값을 확인한다.
      assertThat(database.queryForObject(
          "SELECT total_focus_ms FROM daily_focus WHERE guest_id = ? AND focus_date = ?",
          Long.class, guestId, FOCUS_DATE)).isEqualTo(80_000L);
    } finally {
      database.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClockConfig {

    @Bean
    @Primary
    Clock shutdownTestClock() {
      return Clock.fixed(SHUTDOWN_AT, ZoneOffset.UTC);
    }
  }
}
