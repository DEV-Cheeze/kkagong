package kkagong.be.domain.notice.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.notice.entity.id.NoticeLikeId;
import kkagong.be.domain.notice.enums.NoticeStatus;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@DataJpaTest(showSql = false, properties = {
    "spring.flyway.enabled=true",
    "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class NoticePostgresIntegrationTest {

  private static final String SCHEMA = "notice_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final Instant FIRST_PUBLISHED_AT = Instant.parse("2026-12-16T08:15:00.123456Z");

  @PersistenceContext
  private EntityManager entityManager;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", NoticePostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("V31에서 새 공지는 기본 DRAFT 상태와 비어 있는 최초 게시 시각으로 저장된다")
  void storesNewNoticeAsDraft() {
    assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '31'", Boolean.class))
        .isTrue();
    long noticeId = transaction().execute(ignored -> persistNotice().getNoticeId());

    assertNoticeState(noticeId, NoticeStatus.DRAFT, null);

    // 엔티티가 지정한 상태와 별개로, 상태를 생략한 INSERT에도 V31 기본값이 적용된다.
    String defaultStatus = transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO notice (title, body) VALUES ('기본 상태 공지', '공지 본문') RETURNING status
        """, String.class));
    assertThat(defaultStatus).isEqualTo("DRAFT");
  }

  @Test
  @DisplayName("게시를 내리고 다시 올려도 최초 게시 시각이 DB에 그대로 남는다")
  void preservesFirstPublicationTimeAfterRepublish() {
    long noticeId = transaction().execute(ignored -> persistNotice().getNoticeId());

    transaction().executeWithoutResult(ignored -> entityManager.find(Notice.class, noticeId).publish(FIRST_PUBLISHED_AT));
    assertNoticeState(noticeId, NoticeStatus.PUBLISHED, FIRST_PUBLISHED_AT);

    transaction().executeWithoutResult(ignored -> entityManager.find(Notice.class, noticeId).unpublish());
    assertNoticeState(noticeId, NoticeStatus.DRAFT, FIRST_PUBLISHED_AT);

    transaction().executeWithoutResult(ignored ->
        entityManager.find(Notice.class, noticeId).publish(FIRST_PUBLISHED_AT.plusSeconds(60)));
    assertNoticeState(noticeId, NoticeStatus.PUBLISHED, FIRST_PUBLISHED_AT);
  }

  @Test
  @DisplayName("같은 공지에 같은 게스트의 좋아요를 두 번 삽입하면 DB가 거부한다")
  void rejectsDuplicateLikeForTheSameGuestAndNotice() {
    var fixture = createLikes();
    var persistedId = transaction().execute(ignored -> {
      var like = entityManager.find(NoticeLike.class, new NoticeLikeId(fixture.noticeId(), fixture.guestId()));
      assertThat(like.getCreatedAt()).isNotNull();
      return like.getId();
    });
    assertThat(persistedId).isEqualTo(new NoticeLikeId(fixture.noticeId(), fixture.guestId()));

    // 1차 캐시가 아닌 실제 복합 기본 키로 중복을 판정하도록 새 트랜잭션에서 행을 삽입한다.
    assertThatThrownBy(() -> transaction().executeWithoutResult(ignored -> jdbc.update("""
        INSERT INTO notice_like (notice_id, guest_id) VALUES (?, ?)
        """, fixture.noticeId(), fixture.guestId()))).isInstanceOf(DuplicateKeyException.class);
    assertThat(likes(fixture)).containsExactlyInAnyOrder(
        tuple(fixture.noticeId(), fixture.guestId()), tuple(fixture.noticeId(), fixture.otherGuestId()),
        tuple(fixture.otherNoticeId(), fixture.guestId()), tuple(fixture.otherNoticeId(), fixture.otherGuestId()));
  }

  @ParameterizedTest(name = "{0} 삭제 후 연결된 좋아요만 정리")
  @EnumSource(DeletedParent.class)
  @DisplayName("공지나 게스트가 삭제되면 연결된 좋아요만 DB 외래 키가 정리한다")
  void cascadesLikesWhenNoticeOrGuestIsDeleted(DeletedParent deletedParent) {
    var fixture = createLikes();

    transaction().executeWithoutResult(ignored -> {
      // 서비스의 별도 삭제 없이 부모 행을 지워 ON DELETE CASCADE가 동작하는지 확인한다.
      int deleted = switch (deletedParent) {
        case NOTICE -> jdbc.update("DELETE FROM notice WHERE id = ?", fixture.noticeId());
        case GUEST -> jdbc.update("DELETE FROM guest WHERE guest_id = ?", fixture.guestId());
      };
      assertThat(deleted).isEqualTo(1);
    });

    var expected = switch (deletedParent) {
      case NOTICE -> List.of(tuple(fixture.otherNoticeId(), fixture.guestId()),
          tuple(fixture.otherNoticeId(), fixture.otherGuestId()));
      case GUEST -> List.of(tuple(fixture.noticeId(), fixture.otherGuestId()),
          tuple(fixture.otherNoticeId(), fixture.otherGuestId()));
    };
    assertThat(likes(fixture)).containsExactlyInAnyOrderElementsOf(expected);
  }

  private void assertNoticeState(long noticeId, NoticeStatus status, Instant firstPublishedAt) {
    transaction().executeWithoutResult(ignored -> {
      var notice = entityManager.find(Notice.class, noticeId);
      assertThat(notice.getStatus()).isEqualTo(status);
      assertThat(notice.getFirstPublishedAt()).isEqualTo(firstPublishedAt);
    });
  }

  private Notice persistNotice() {
    var notice = Notice.builder().title("운영 공지").body("공지 본문").build();
    entityManager.persist(notice);
    return notice;
  }

  private Guest persistGuest(String nickname) {
    var guest = Guest.create(null, nickname, null);
    guest.assignToken(UUID.randomUUID().toString());
    entityManager.persist(guest);
    return guest;
  }

  private LikesFixture createLikes() {
    return transaction().execute(ignored -> {
      var notice = persistNotice();
      var otherNotice = persistNotice();
      notice.publish(FIRST_PUBLISHED_AT);
      otherNotice.publish(FIRST_PUBLISHED_AT);
      var guest = persistGuest("공지 독자");
      var otherGuest = persistGuest("다른 독자");
      entityManager.persist(new NoticeLike(notice, guest));
      entityManager.persist(new NoticeLike(notice, otherGuest));
      entityManager.persist(new NoticeLike(otherNotice, guest));
      entityManager.persist(new NoticeLike(otherNotice, otherGuest));
      return new LikesFixture(notice.getNoticeId(), otherNotice.getNoticeId(), guest.getGuestId(), otherGuest.getGuestId());
    });
  }

  private List<Tuple> likes(LikesFixture fixture) {
    return jdbc.query("SELECT notice_id, guest_id FROM notice_like WHERE notice_id IN (?, ?)",
        (row, index) -> tuple(row.getLong("notice_id"), row.getLong("guest_id")), fixture.noticeId(), fixture.otherNoticeId());
  }

  private TransactionTemplate transaction() {
    return new TransactionTemplate(transactionManager);
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record LikesFixture(long noticeId, long otherNoticeId, long guestId, long otherGuestId) {
  }

  private enum DeletedParent {
    NOTICE,
    GUEST
  }
}
