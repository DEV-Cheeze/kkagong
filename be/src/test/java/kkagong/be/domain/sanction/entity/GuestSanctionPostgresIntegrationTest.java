package kkagong.be.domain.sanction.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.service.CaseEvidencePurgePlanner;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.report.entity.Report;
import kkagong.be.domain.report.enums.ReportType;
import kkagong.be.domain.sanction.entity.GuestSanctionAudit.Action;
import kkagong.be.domain.sanction.enums.GuestSanctionType;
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
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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
@Import(GuestDeletionService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class GuestSanctionPostgresIntegrationTest {

  private static final String SCHEMA = "guest_sanction_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final Instant APPLIED_AT = Instant.parse("2026-12-16T04:00:00.123456Z");
  private static final Instant EXPIRES_AT = APPLIED_AT.plusSeconds(3600);
  private static final Instant RELEASED_AT = APPLIED_AT.plusSeconds(900);
  private static final String APPLY_REASON = "공동 카페 이용 방해 확인";
  private static final String RELEASE_REASON = "검토를 마친 뒤 이용 제한 해제";

  @PersistenceContext
  private EntityManager entityManager;

  @Autowired
  private GuestDeletionService guestDeletionService;

  // 제재 행의 외래 키를 확인하는 JPA 테스트에서 사건 자료 파기 계획은 대역으로 둔다.
  @MockitoBean
  private CaseEvidencePurgePlanner evidencePurgePlanner;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", GuestSanctionPostgresIntegrationTest::jdbcUrl);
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
  @DisplayName("V25가 제재와 제재 감사 이력 테이블을 생성한다")
  void appliesSanctionMigration() {
    assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '25'", Boolean.class))
        .isTrue();
    assertThat(jdbc.queryForObject("SELECT to_regclass('guest_sanction') IS NOT NULL", Boolean.class)).isTrue();
    assertThat(jdbc.queryForObject("SELECT to_regclass('guest_sanction_audit') IS NOT NULL", Boolean.class)).isTrue();
  }

  @ParameterizedTest
  @EnumSource(GuestSanctionType.class)
  @DisplayName("조치 4종을 각각 저장하고 강제 퇴장의 좌석 참여 ID를 유지한다")
  void persistsEachSanctionType(GuestSanctionType type) {
    UUID participationId = type == GuestSanctionType.ROOM_KICK ? UUID.randomUUID() : null;
    long sanctionId = transaction().execute(ignored ->
        persistSanction(persistGuest("제재 대상"), null, type, participationId, null).getSanctionId());

    transaction().executeWithoutResult(ignored -> {
      var saved = entityManager.find(GuestSanction.class, sanctionId);
      assertThat(saved.getType()).isEqualTo(type);
      assertThat(saved.getTargetParticipationId()).isEqualTo(participationId);
      assertThat(saved.getAppliedAt()).isEqualTo(APPLIED_AT);
      assertThat(saved.getExpiresAt()).isNull();
      assertThat(saved.getReleasedAt()).isNull();
    });
  }

  @ParameterizedTest
  @EnumSource(value = GuestSanctionType.class, names = {"SHARED_ROOM_RESTRICTION", "FULL_SERVICE_RESTRICTION"})
  @DisplayName("공동 카페와 전체 서비스 제한은 기간제와 무기한을 각각 저장하고 해제한다")
  void persistsTermAndIndefiniteRestrictions(GuestSanctionType type) {
    var sanctionIds = transaction().execute(ignored -> {
      var guest = persistGuest("제한 대상");
      var timed = persistSanction(guest, null, type, null, EXPIRES_AT);
      var indefinite = persistSanction(guest, null, type, null, null);
      return List.of(timed.getSanctionId(), indefinite.getSanctionId());
    });

    transaction().executeWithoutResult(ignored -> {
      var timed = entityManager.find(GuestSanction.class, sanctionIds.getFirst());
      var indefinite = entityManager.find(GuestSanction.class, sanctionIds.getLast());
      assertThat(timed.getExpiresAt()).isEqualTo(EXPIRES_AT);
      assertThat(indefinite.getExpiresAt()).isNull();

      // 기간제 만료 경계에서 무기한 제한만 수동 해제되고 기간제의 해제 시각은 비어 있다.
      assertThat(timed.release(EXPIRES_AT)).isFalse();
      assertThat(indefinite.release(EXPIRES_AT)).isTrue();
    });

    transaction().executeWithoutResult(ignored -> {
      assertThat(entityManager.find(GuestSanction.class, sanctionIds.getFirst()).getReleasedAt()).isNull();
      assertThat(entityManager.find(GuestSanction.class, sanctionIds.getLast()).getReleasedAt()).isEqualTo(EXPIRES_AT);
    });
  }

  @Test
  @DisplayName("참여 ID가 빠진 강제 퇴장과 적용 시각에 만료되는 기간제 제한은 DB가 거부한다")
  void rejectsInvalidSanctionDataAtTheDatabase() {
    long guestId = transaction().execute(ignored -> persistGuest("검증 대상").getGuestId());
    var appliedAt = APPLIED_AT.atOffset(ZoneOffset.UTC);

    assertThatThrownBy(() -> jdbc.update("""
        INSERT INTO guest_sanction (guest_id, type, applied_at) VALUES (?, 'ROOM_KICK', ?)
        """, guestId, appliedAt))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("guest_sanction_kick_participation");
    assertThatThrownBy(() -> jdbc.update("""
        INSERT INTO guest_sanction (guest_id, type, applied_at, expires_at)
        VALUES (?, 'SHARED_ROOM_RESTRICTION', ?, ?)
        """, guestId, appliedAt, appliedAt))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("guest_sanction_expiration");
  }

  @Test
  @DisplayName("관련 신고와 제재 적용·해제 사유, 운영자, 처리 시각을 저장한다")
  void preservesReportLinkAndStoresApplyAndReleaseAudits() {
    var fixture = createReleasedSanction();

    assertStoredSanctionAndAudits(fixture, fixture.guestId(), fixture.reportId());

    // 같은 조치에 적용 감사가 다시 기록되는 것을 DB에서 막는다.
    assertThatThrownBy(() -> jdbc.update("""
        INSERT INTO guest_sanction_audit (sanction_id, actor_operator_id, actor_role, action, reason, created_at)
        SELECT sanction_id, actor_operator_id, actor_role, action, reason, created_at
        FROM guest_sanction_audit WHERE sanction_id = ? AND action = 'APPLY'
        """, fixture.sanctionId()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("guest_sanction_audit_action_once");
  }

  @Test
  @DisplayName("게스트 삭제 시 대상 참조만 null이 되고 신고 연결과 조치·감사 이력은 유지된다")
  void preservesSanctionAndAuditsAfterGuestDeletion() {
    var fixture = createReleasedSanction();

    assertThat(guestDeletionService.deleteGuest(fixture.guestId())).isTrue();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest WHERE guest_id = ?", Long.class, fixture.guestId()))
        .isZero();

    assertStoredSanctionAndAudits(fixture, null, fixture.reportId());
  }

  @Test
  @DisplayName("신고 삭제 시 신고 참조만 null이 되고 대상 연결과 조치·감사 이력은 유지된다")
  void preservesSanctionAndAuditsAfterReportDeletion() {
    var fixture = createReleasedSanction();

    // 데이터소스의 자동 커밋이 꺼져 있으므로 신고 삭제를 커밋한 뒤 참조를 다시 읽는다.
    transaction().executeWithoutResult(ignored ->
        assertThat(jdbc.update("DELETE FROM report WHERE id = ?", fixture.reportId())).isEqualTo(1));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM report WHERE id = ?", Long.class, fixture.reportId()))
        .isZero();

    assertStoredSanctionAndAudits(fixture, fixture.guestId(), null);
  }

  private LinkedSanction createReleasedSanction() {
    var fixture = transaction().execute(ignored -> {
      var reporter = persistGuest("신고자");
      var target = persistGuest("제재 대상");
      var report = Report.builder().reporter(reporter).target(target).type(ReportType.BUG_ABUSE)
          .occurredAt(APPLIED_AT.minusSeconds(60)).roomId(1L).targetNickname(target.getNickname()).build();
      entityManager.persist(report);

      var manager = OperatorAccount.createManager(persistGuest("매니저").getGuestId());
      var administrator = OperatorAccount.createInitialAdmin("sanction-admin-" + UUID.randomUUID(), "test-hash");
      entityManager.persist(manager);
      entityManager.persist(administrator);

      var sanction = persistSanction(target, report, GuestSanctionType.SHARED_ROOM_RESTRICTION, null, EXPIRES_AT);
      entityManager.persist(new GuestSanctionAudit(sanction, manager.getOperatorId(), manager.getRole(),
          Action.APPLY, APPLY_REASON, APPLIED_AT));
      return new LinkedSanction(sanction.getSanctionId(), target.getGuestId(), report.getReportId(),
          manager.getOperatorId(), administrator.getOperatorId());
    });

    // 적용을 커밋한 뒤 새 트랜잭션에서 수동 해제와 해제 감사를 저장한다.
    transaction().executeWithoutResult(ignored -> {
      var sanction = entityManager.find(GuestSanction.class, fixture.sanctionId());
      var administrator = entityManager.find(OperatorAccount.class, fixture.administratorId());
      assertThat(sanction.release(RELEASED_AT)).isTrue();
      entityManager.persist(new GuestSanctionAudit(sanction, administrator.getOperatorId(), administrator.getRole(),
          Action.RELEASE, RELEASE_REASON, RELEASED_AT));
    });
    return fixture;
  }

  private void assertStoredSanctionAndAudits(LinkedSanction fixture, Long expectedGuestId, Long expectedReportId) {
    transaction().executeWithoutResult(ignored -> {
      var sanction = entityManager.find(GuestSanction.class, fixture.sanctionId());
      assertThat(sanction).isNotNull();
      Long guestId = sanction.getGuest() == null ? null : sanction.getGuest().getGuestId();
      Long reportId = sanction.getReport() == null ? null : sanction.getReport().getReportId();
      assertThat(guestId).isEqualTo(expectedGuestId);
      assertThat(reportId).isEqualTo(expectedReportId);
      assertThat(sanction.getType()).isEqualTo(GuestSanctionType.SHARED_ROOM_RESTRICTION);
      assertThat(sanction.getAppliedAt()).isEqualTo(APPLIED_AT);
      assertThat(sanction.getExpiresAt()).isEqualTo(EXPIRES_AT);
      assertThat(sanction.getReleasedAt()).isEqualTo(RELEASED_AT);

      var audits = entityManager.createQuery("""
          SELECT audit FROM GuestSanctionAudit audit
          WHERE audit.sanction.sanctionId = :sanctionId ORDER BY audit.id
          """, GuestSanctionAudit.class)
          .setParameter("sanctionId", fixture.sanctionId())
          .getResultList();
      assertThat(audits)
          .extracting(GuestSanctionAudit::getAction, GuestSanctionAudit::getActorOperatorId,
              GuestSanctionAudit::getActorRole, GuestSanctionAudit::getReason, GuestSanctionAudit::getCreatedAt)
          .containsExactly(
              tuple(Action.APPLY, fixture.managerId(), OperatorRole.MANAGER, APPLY_REASON, APPLIED_AT),
              tuple(Action.RELEASE, fixture.administratorId(), OperatorRole.ADMIN, RELEASE_REASON, RELEASED_AT));
    });
  }

  private GuestSanction persistSanction(Guest guest, Report report, GuestSanctionType type, UUID participationId,
      Instant expiresAt) {
    var sanction = GuestSanction.builder().guest(guest).report(report).type(type)
        .targetParticipationId(participationId).appliedAt(APPLIED_AT).expiresAt(expiresAt).build();
    entityManager.persist(sanction);
    return sanction;
  }

  private Guest persistGuest(String nickname) {
    var guest = Guest.create(null, nickname, null);
    guest.assignToken(UUID.randomUUID().toString());
    entityManager.persist(guest);
    return guest;
  }

  private TransactionTemplate transaction() {
    return new TransactionTemplate(transactionManager);
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record LinkedSanction(long sanctionId, long guestId, long reportId, long managerId, long administratorId) {
  }
}
