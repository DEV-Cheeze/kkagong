package kkagong.be.domain.notification;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import kkagong.be.domain.notification.enums.GuestNotificationType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@TestComponent
public class GuestNotificationTestSupport {

  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  private final ThreadPoolTaskExecutor executor;

  public GuestNotificationTestSupport(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
      @Qualifier("guestNotificationExecutor") ThreadPoolTaskExecutor executor) {
    this.jdbc = jdbc;
    this.transaction = new TransactionTemplate(transactionManager);
    this.executor = executor;
  }

  public void assertOnlyRecipient(GuestNotificationType type, long sourceId, long guestId) {
    awaitWrites();
    assertThat(jdbc.queryForList("SELECT guest_id FROM guest_notification WHERE type = ? AND source_id = ?",
        Long.class, type.name(), sourceId)).containsExactly(guestId);
  }

  public void assertNoNotification(GuestNotificationType type, long guestId) {
    awaitWrites();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM guest_notification WHERE type = ? AND guest_id = ?",
        Long.class, type.name(), guestId)).isZero();
  }

  public void rejectNotificationInsert(GuestNotificationType type, long guestId) {
    transaction.executeWithoutResult(ignored -> jdbc.execute("""
        ALTER TABLE guest_notification ADD CONSTRAINT reject_test_notification_insert
        CHECK (guest_id <> %d OR type <> '%s') NOT VALID
        """.formatted(guestId, type.name())));
  }

  public void restoreNotificationInsert() {
    awaitWrites();
    transaction.executeWithoutResult(ignored ->
        jdbc.execute("ALTER TABLE guest_notification DROP CONSTRAINT reject_test_notification_insert"));
  }

  public void rejectSourceCommit(String table) {
    transaction.executeWithoutResult(ignored -> {
      // 원본의 변경과 이벤트 발행이 끝난 뒤 PostgreSQL 커밋에서 요청을 실패시킨다.
      jdbc.execute("""
          CREATE FUNCTION reject_test_notification_source_commit() RETURNS trigger
          LANGUAGE plpgsql AS $$
          BEGIN
            RAISE EXCEPTION 'reject_test_notification_source_commit';
          END;
          $$
          """);
      jdbc.execute("""
          CREATE CONSTRAINT TRIGGER reject_test_notification_source_commit
          AFTER INSERT OR UPDATE ON %s DEFERRABLE INITIALLY DEFERRED
          FOR EACH ROW EXECUTE FUNCTION reject_test_notification_source_commit()
          """.formatted(table));
    });
  }

  public void restoreSourceCommit(String table) {
    transaction.executeWithoutResult(ignored -> {
      jdbc.execute("DROP TRIGGER reject_test_notification_source_commit ON " + table);
      jdbc.execute("DROP FUNCTION reject_test_notification_source_commit()");
    });
  }

  private void awaitWrites() {
    // 단일 알림 작업 스레드의 대기열 끝에 작업을 추가해 앞선 저장과 실패 처리가 끝났음을 확인한다.
    assertThatCode(() -> executor.submit(() -> {}).get(8, SECONDS)).doesNotThrowAnyException();
  }
}
