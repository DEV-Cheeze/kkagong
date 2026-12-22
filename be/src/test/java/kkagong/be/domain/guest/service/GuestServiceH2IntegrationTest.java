package kkagong.be.domain.guest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Stream;
import javax.sql.DataSource;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.dto.GuestSettings;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.dto.response.GuestMeResponse;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.entity.GuestSession;
import kkagong.be.domain.guest.entity.GuestSetting;
import kkagong.be.domain.guest.enums.CharacterType;
import kkagong.be.domain.guest.enums.DrinkType;
import kkagong.be.domain.guest.enums.WorkPose;
import kkagong.be.domain.guest.repository.GuestIdentityRepository;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.repository.GuestSessionRepository;
import kkagong.be.domain.guest.repository.GuestSettingRepository;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@DataJpaTest(showSql = false, properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
    "spring.jpa.properties.hibernate.highlight_sql=false"
})
@AutoConfigureTestDatabase(replace = Replace.ANY)
@ActiveProfiles("test")
@Import({GuestService.class, GuestIdentityRepository.class, GuestSettingService.class, AuthService.class,
    SessionTokenGenerator.class,
    InMemoryVisitStore.class, InMemoryTimerStore.class, GuestServiceH2IntegrationTest.AuthTestConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class GuestServiceH2IntegrationTest {

  @TestConfiguration(proxyBeanMethods = false)
  static class AuthTestConfig {

    @Bean
    Clock clock() {
      return Clock.systemUTC();
    }

    @Bean
    MeterRegistry meterRegistry() {
      return new SimpleMeterRegistry();
    }
  }

  @Autowired
  private GuestService guestService;

  @Autowired
  private AuthService authService;

  @Autowired
  private GuestSettingService guestSettingService;

  @Autowired
  private GuestRepository guestRepository;

  @Autowired
  private GuestSessionRepository guestSessions;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private DataSource dataSource;

  @MockitoSpyBean
  private SessionTokenGenerator sessionTokenGenerator;

  @MockitoSpyBean
  private GuestSettingRepository guestSettingRepository;

  @BeforeEach
  void prepareDatabase() throws SQLException {
    clearTestDatabase();
  }

  @AfterEach
  void cleanDatabase() throws SQLException {
    clearTestDatabase();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("profileSelections")
  @DisplayName("프로필 선택·미선택 8조합을 실제 H2에 커밋하고 JDBC로 다시 읽어 검증한다")
  void commitsGuestWithSessionAndResolvedProfile(
      String scenario,
      GuestSignUpRequest request,
      String expectedNickname,
      CharacterType expectedCharacterType,
      DrinkType expectedDrinkType) {
    String token = guestService.guestSignUp(request);

    assertThat(token).matches("[0-9a-f]{64}");
    assertThat(guestCount()).isEqualTo(1);
    String expectedHash = sessionTokenGenerator.hashForLookup(token);

    // 테스트 바깥 트랜잭션 없이 서비스가 커밋한 행을 JDBC로 읽어 JPA 캐시와 구분한다.
    StoredGuest storedGuest = findGuestBySessionHash(expectedHash);
    assertThat(storedGuest.guestId()).isPositive();
    assertThat(storedGuest.nickname()).isEqualTo(expectedNickname);
    assertThat(storedGuest.characterType()).isEqualTo(expectedCharacterType.name());
    assertThat(storedGuest.drinkType()).isEqualTo(expectedDrinkType.name());
    assertThat(storedGuest.authTokenHash()).isNull();
    assertThat(expectedHash).matches("[0-9a-f]{64}").isNotEqualTo(token);
    assertThat(storedGuest.lastSeenAt()).isNotNull();
    assertThat(storedGuest.expiresAt()).isEqualTo(storedGuest.lastSeenAt().plusDays(30));
    assertThat(storedGuest.createdAt()).isNotNull();
    assertThat(storedGuest.lastModifiedAt()).isNotNull();
  }

  private static Stream<Arguments> profileSelections() {
    return Stream.of(
        Arguments.of("전체 미선택",
            new GuestSignUpRequest(null, null, null),
            "까공이", CharacterType.Default_Male, DrinkType.Americano_ICE),
        Arguments.of("닉네임만 선택",
            new GuestSignUpRequest("선택닉네임", null, null),
            "선택닉네임", CharacterType.Default_Male, DrinkType.Americano_ICE),
        Arguments.of("캐릭터만 선택",
            new GuestSignUpRequest(null, CharacterType.Default_Female, null),
            "까공이", CharacterType.Default_Female, DrinkType.Americano_ICE),
        Arguments.of("음료만 선택",
            new GuestSignUpRequest(null, null, DrinkType.CafeLatte_ICE),
            "까공이", CharacterType.Default_Male, DrinkType.CafeLatte_ICE),
        Arguments.of("닉네임·캐릭터 선택",
            new GuestSignUpRequest("선택닉네임", CharacterType.Default_Female, null),
            "선택닉네임", CharacterType.Default_Female, DrinkType.Americano_ICE),
        Arguments.of("닉네임·음료 선택",
            new GuestSignUpRequest("선택닉네임", null, DrinkType.CafeLatte_ICE),
            "선택닉네임", CharacterType.Default_Male, DrinkType.CafeLatte_ICE),
        Arguments.of("캐릭터·음료 선택",
            new GuestSignUpRequest(null, CharacterType.Default_Female, DrinkType.CafeLatte_ICE),
            "까공이", CharacterType.Default_Female, DrinkType.CafeLatte_ICE),
        Arguments.of("전체 선택",
            new GuestSignUpRequest(
                "선택닉네임", CharacterType.Default_Female, DrinkType.CafeLatte_ICE),
            "선택닉네임", CharacterType.Default_Female, DrinkType.CafeLatte_ICE)
    );
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("nicknamesWithSurroundingWhitespace")
  @DisplayName("앞뒤 공백을 제거한 닉네임을 실제 H2에 커밋한다")
  void commitsGuestWithTrimmedNickname(
      String scenario, String nickname, String expectedNickname) {
    String token = guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null));

    assertThat(guestCount()).isEqualTo(1);
    StoredGuest storedGuest = findGuestBySessionHash(sessionTokenGenerator.hashForLookup(token));
    assertThat(storedGuest.nickname()).isEqualTo(expectedNickname);
  }

  private static Stream<Arguments> nicknamesWithSurroundingWhitespace() {
    return Stream.of(
        Arguments.of("앞뒤 공백 제거", " 까공 ", "까공"),
        Arguments.of("공백 제거 후 길이 상한 12자", " 123456789012 ", "123456789012"),
        Arguments.of("닉네임 내부 공백 유지", " 공부 하는 사람 ", "공부 하는 사람")
    );
  }

  @ParameterizedTest
  @EmptySource
  @ValueSource(strings = {" ", "   ", "\t\n"})
  @DisplayName("첫 생성의 빈 문자열이나 공백뿐인 닉네임은 기본 닉네임으로 실제 H2에 커밋한다")
  void commitsDefaultNicknameForBlankInput(String nickname) {
    GuestSignUpRequest request = new GuestSignUpRequest(
        nickname, CharacterType.Default_Female, DrinkType.Americano_ICE);

    String token = guestService.guestSignUp(request);

    assertThat(guestCount()).isEqualTo(1);
    StoredGuest storedGuest = findGuestBySessionHash(sessionTokenGenerator.hashForLookup(token));
    assertThat(storedGuest.nickname()).isEqualTo("까공이");
    assertThat(storedGuest.characterType()).isEqualTo(CharacterType.Default_Female.name());
    assertThat(storedGuest.drinkType()).isEqualTo(DrinkType.Americano_ICE.name());
  }

  @Test
  @DisplayName("같은 닉네임으로 두 번 가입하면 서로 다른 게스트와 토큰 해시가 저장된다")
  void separateSignUpsPersistSeparateGuests() {
    GuestSignUpRequest request = new GuestSignUpRequest(
        "같은닉네임", CharacterType.Default_Female, DrinkType.CafeLatte_ICE);

    String firstToken = guestService.guestSignUp(request);
    String secondToken = guestService.guestSignUp(request);

    assertThat(firstToken).isNotEqualTo(secondToken);
    assertThat(guestCount()).isEqualTo(2);
    StoredGuest firstGuest = findGuestBySessionHash(sessionTokenGenerator.hashForLookup(firstToken));
    StoredGuest secondGuest = findGuestBySessionHash(sessionTokenGenerator.hashForLookup(secondToken));
    assertThat(firstGuest.guestId()).isNotEqualTo(secondGuest.guestId());
    assertThat(firstGuest.nickname()).isEqualTo(secondGuest.nickname());
    assertThat(firstGuest.authTokenHash()).isNull();
    assertThat(secondGuest.authTokenHash()).isNull();
  }

  @Test
  @DisplayName("닉네임 검증 실패 시 실제 DB에 게스트가 남지 않는다")
  void invalidNicknameDoesNotInsertGuest() {
    GuestSignUpRequest request = new GuestSignUpRequest("a".repeat(13), null, null);

    assertThatThrownBy(() -> guestService.guestSignUp(request))
        .isInstanceOfSatisfying(ErrorException.class,
            exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.NICKNAME_TOO_LONG));
    assertThat(guestCount()).isZero();
  }

  @Test
  @DisplayName("토큰 발급 실패 시 실제 DB에 게스트가 남지 않는다")
  void tokenGenerationFailureDoesNotInsertGuest() {
    IllegalStateException failure = new IllegalStateException("토큰 발급 실패");
    doThrow(failure).when(sessionTokenGenerator).generate();

    assertThatThrownBy(
        () -> guestService.guestSignUp(new GuestSignUpRequest(null, null, null)))
        .isSameAs(failure);
    assertThat(guestCount()).isZero();
  }

  @Test
  @DisplayName("해시 계산 실패 시 실제 DB에 게스트가 남지 않는다")
  void tokenHashingFailureDoesNotInsertGuest() {
    IllegalStateException failure = new IllegalStateException("해시 계산 실패");
    doThrow(failure).when(sessionTokenGenerator).hashForLookup(anyString());

    assertThatThrownBy(
        () -> guestService.guestSignUp(new GuestSignUpRequest(null, null, null)))
        .isSameAs(failure);
    assertThat(guestCount()).isZero();
  }

  @Test
  @DisplayName("DB의 토큰 해시 UNIQUE 제약이 두 번째 가입을 거부하고 기존 행을 보존한다")
  void duplicateTokenHashRollsBackSecondSignUp() {
    String fixedToken = "a".repeat(64);
    doReturn(fixedToken).when(sessionTokenGenerator).generate();
    GuestSignUpRequest firstRequest = new GuestSignUpRequest(
        "첫게스트", CharacterType.Default_Male, DrinkType.Americano_ICE);
    String firstToken = guestService.guestSignUp(firstRequest);
    String hash = sessionTokenGenerator.hashForLookup(firstToken);
    StoredGuest original = findGuestBySessionHash(hash);

    assertThatThrownBy(() -> guestService.guestSignUp(
        new GuestSignUpRequest("두번째게스트", CharacterType.Default_Female, DrinkType.CafeLatte_ICE)))
        .isInstanceOf(DataIntegrityViolationException.class)
        .rootCause()
        .isInstanceOfSatisfying(SQLException.class,
            exception -> assertThat(exception.getSQLState()).isEqualTo("23505"));

    assertThat(guestCount()).isEqualTo(1);
    assertThat(findGuestBySessionHash(hash)).isEqualTo(original);
    assertThat(settingCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("가입 성공 시 게스트와 공통 설정 기본값 한 행이 함께 커밋된다")
  void signUpCommitsGuestAndDefaultSettingsTogether() {
    String token = guestService.guestSignUp(new GuestSignUpRequest(null, null, null));
    StoredGuest guest = findGuestBySessionHash(sessionTokenGenerator.hashForLookup(token));

    assertThat(guestCount()).isEqualTo(1);
    assertThat(settingCount()).isEqualTo(1);
    assertDefaultSettings(findSettings(guest.guestId()), guest.guestId());
  }

  @Test
  @DisplayName("공통 설정 저장이 실패하면 가입 토큰을 반환하지 않고 게스트 생성도 함께 롤백된다")
  void defaultSettingsFailureRollsBackGuestSignUp() {
    DataIntegrityViolationException failure =
        new DataIntegrityViolationException("공통 설정 저장 실패");
    doThrow(failure).when(guestSettingRepository).save(any(GuestSetting.class));

    assertThatThrownBy(
        () -> guestService.guestSignUp(new GuestSignUpRequest(null, null, null)))
        .isSameAs(failure);

    assertThat(guestCount()).isZero();
    assertThat(settingCount()).isZero();
  }

  @Test
  @DisplayName("설정 초기화 서비스는 기존 게스트에 기본값을 실제 H2에 커밋한다")
  void settingServiceCommitsDefaultSettings() {
    LocalDateTime now = LocalDateTime.now();
    StoredGuest storedGuest = createStoredGuest("c".repeat(64), now, now.plusDays(30));
    Guest guest = guestRepository.findById(storedGuest.guestId()).orElseThrow();

    guestSettingService.initialize(guest);

    assertThat(guestCount()).isEqualTo(1);
    assertThat(settingCount()).isEqualTo(1);
    assertDefaultSettings(findSettings(storedGuest.guestId()), storedGuest.guestId());
  }

  @Test
  @DisplayName("재방문은 저장된 프로필과 설정을 반환하고 기존 게스트의 만료를 30일 연장한다")
  void visitReturnsStoredGuestAndSettingsAndCommitsRenewal() {
    String token = guestService.guestSignUp(new GuestSignUpRequest(
        "재방문게스트", CharacterType.Default_Female, DrinkType.CafeLatte_ICE));
    String tokenHash = sessionTokenGenerator.hashForLookup(token);
    long guestId = findGuestBySessionHash(tokenHash).guestId();
    LocalDateTime previousVisit = LocalDateTime.now().minusDays(10);
    jdbcTemplate.update("update guest set last_seen_at = ?, expires_at = ? where guest_id = ?",
        previousVisit, previousVisit.plusDays(30), guestId);
    jdbcTemplate.update("""
        update guest_setting
        set focus_seconds = 2700, short_break_seconds = 480, long_break_seconds = 1200,
            auto_transition = true, share_current_task = false, preferred_work_pose = 'READING',
            end_sound_enabled = false, master_muted = true
        where guest_id = ?
        """, guestId);
    StoredSettings storedSettings = findSettings(guestId);

    LocalDateTime before = LocalDateTime.now().minusSeconds(1);
    var renewal = guestService.getMeAndRenewVisit(guestId, token);
    LocalDateTime after = LocalDateTime.now().plusSeconds(1);

    assertThat(renewal.response()).isEqualTo(new GuestMeResponse(
        new GuestProfile("재방문게스트", CharacterType.Default_Female, DrinkType.CafeLatte_ICE),
        new GuestSettings(2700, 480, 1200, true, false, WorkPose.READING, false, true, true),
        Long.toString(guestId), "아이스 카페라떼", List.of()));
    StoredGuest renewed = findGuestBySessionHash(tokenHash);
    assertThat(renewed.guestId()).isEqualTo(guestId);
    assertThat(renewed.lastSeenAt()).isBetween(before, after);
    assertThat(renewed.expiresAt()).isEqualTo(renewed.lastSeenAt().plusDays(30));
    assertThat(renewal.expiresAt())
        .isEqualTo(renewed.expiresAt().atZone(ZoneId.systemDefault()).toInstant());
    assertThat(findSettings(guestId)).isEqualTo(storedSettings);
    assertThat(guestCount()).isEqualTo(1);
    assertThat(settingCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("정상 방문 갱신은 최근 방문을 현재로 바꾸고 그 시각부터 만료를 30일 연장해 커밋한다")
  void renewalCommitsLastSeenAndThirtyDayExpiration() {
    LocalDateTime previousVisit = LocalDateTime.now().minusDays(10);
    StoredGuest guest = createStoredGuest(
        "d".repeat(64), previousVisit, previousVisit.plusDays(30));
    LocalDateTime before = LocalDateTime.now().minusSeconds(1);

    guestService.renewGuestExpiration(guest.guestId());

    LocalDateTime after = LocalDateTime.now().plusSeconds(1);
    StoredGuest renewed = findGuestByHash(guest.authTokenHash());
    assertSoftly(softly -> {
      softly.assertThat(renewed.lastSeenAt()).isBetween(before, after);
      softly.assertThat(renewed.expiresAt()).isEqualTo(renewed.lastSeenAt().plusDays(30));
      softly.assertThat(renewed.expiresAt()).isAfter(after);
    });
    assertThat(guestCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("한 게스트의 기간 갱신은 다른 게스트의 프로필과 보관 시각을 변경하지 않는다")
  void renewalDoesNotChangeAnotherGuest() {
    LocalDateTime now = LocalDateTime.now();
    StoredGuest first = createStoredGuest("e".repeat(64), now, now.plusDays(30));
    StoredGuest other = createStoredGuest("f".repeat(64), now, now.plusDays(30));

    guestService.renewGuestExpiration(first.guestId());

    assertThat(guestCount()).isEqualTo(2);
    assertThat(findGuestByHash(other.authTokenHash())).isEqualTo(other);
  }

  @Test
  @DisplayName("같은 토큰을 반복 검증해도 게스트의 방문·만료 시각과 저장된 설정을 유지한다")
  void repeatedAuthenticationPreservesStoredGuestAndSettings() {
    String token = "1".repeat(64);
    LocalDateTime previousVisit = LocalDateTime.now().minusDays(1);
    StoredGuest original = createStoredGuestWithSession(
        token, previousVisit, previousVisit.plusDays(30));
    guestSettingService.initialize(guestRepository.findById(original.guestId()).orElseThrow());
    jdbcTemplate.update("""
        update guest_setting
        set focus_seconds = 3000, auto_transition = true, share_current_task = false,
            end_sound_enabled = false, master_muted = true
        where guest_id = ?
        """, original.guestId());
    StoredSettings originalSettings = findSettings(original.guestId());

    assertThat(authService.validateHttpSession(token)).isEqualTo(original.guestId());
    assertThat(authService.validateHttpSession(token)).isEqualTo(original.guestId());

    assertThat(guestCount()).isEqualTo(1);
    assertThat(settingCount()).isEqualTo(1);
    assertThat(findSettings(original.guestId())).isEqualTo(originalSettings);
    assertThat(findGuestByHash(original.authTokenHash())).isEqualTo(original);
  }

  @Test
  @DisplayName("만료된 토큰은 실제 DB에서도 거부하고 최근 방문과 만료 시각을 연장하지 않는다")
  void expiredAuthenticationDoesNotRenewStoredGuest() {
    String token = "2".repeat(64);
    LocalDateTime expiresAt = LocalDateTime.now().minusSeconds(1);
    StoredGuest original = createStoredGuestWithSession(token, expiresAt.minusDays(30), expiresAt);

    assertThatThrownBy(() -> authService.validateHttpSession(token))
        .isInstanceOfSatisfying(ErrorException.class,
            exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.EXPIRED_TOKEN));

    assertThat(guestCount()).isEqualTo(1);
    assertThat(findGuestByHash(original.authTokenHash())).isEqualTo(original);
  }

  @Test
  @DisplayName("미등록 토큰의 인증 실패는 새 게스트나 설정을 생성하지 않는다")
  void unregisteredAuthenticationDoesNotCreateRows() {
    assertThatThrownBy(() -> authService.validateHttpSession("3".repeat(64)))
        .isInstanceOfSatisfying(ErrorException.class,
            exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED));

    assertThat(guestCount()).isZero();
    assertThat(settingCount()).isZero();
  }

  private StoredGuest createStoredGuestWithSession(
      String token, LocalDateTime lastSeenAt, LocalDateTime expiresAt) {
    StoredGuest stored = createStoredGuest(token, lastSeenAt, expiresAt);
    ZoneId zone = ZoneId.systemDefault();
    guestSessions.saveAndFlush(new GuestSession(guestRepository.getReferenceById(stored.guestId()),
        stored.authTokenHash(), lastSeenAt.atZone(zone).toInstant(), expiresAt.atZone(zone).toInstant()));
    return stored;
  }

  private StoredGuest createStoredGuest(
      String token, LocalDateTime lastSeenAt, LocalDateTime expiresAt) {
    Guest guest = Guest.create(null, "기존게스트", null);
    String hash = sessionTokenGenerator.hashForLookup(token);
    guest.assignToken(hash);
    Guest savedGuest = guestRepository.saveAndFlush(guest);
    jdbcTemplate.update("update guest set last_seen_at = ?, expires_at = ? where guest_id = ?",
        lastSeenAt, expiresAt, savedGuest.getGuestId());
    return findGuestByHash(hash);
  }

  private long settingCount() {
    return jdbcTemplate.queryForObject("select count(*) from guest_setting", Long.class);
  }

  private StoredSettings findSettings(long guestId) {
    return jdbcTemplate.queryForObject("""
        select guest_id, focus_seconds, short_break_seconds, long_break_seconds,
               auto_transition, share_current_task, preferred_work_pose,
               end_sound_enabled, master_muted, created_at, last_modified_at
        from guest_setting
        where guest_id = ?
        """, (resultSet, rowNumber) -> new StoredSettings(
        resultSet.getLong("guest_id"),
        resultSet.getInt("focus_seconds"),
        resultSet.getInt("short_break_seconds"),
        resultSet.getInt("long_break_seconds"),
        resultSet.getBoolean("auto_transition"),
        resultSet.getBoolean("share_current_task"),
        resultSet.getString("preferred_work_pose"),
        resultSet.getBoolean("end_sound_enabled"),
        resultSet.getBoolean("master_muted"),
        resultSet.getObject("created_at", LocalDateTime.class),
        resultSet.getObject("last_modified_at", LocalDateTime.class)
    ), guestId);
  }

  private void assertDefaultSettings(StoredSettings settings, long guestId) {
    assertThat(settings.guestId()).isEqualTo(guestId);
    assertThat(settings.focusSeconds()).isEqualTo(1500);
    assertThat(settings.shortBreakSeconds()).isEqualTo(300);
    assertThat(settings.longBreakSeconds()).isEqualTo(900);
    assertThat(settings.autoTransition()).isTrue();
    assertThat(settings.shareCurrentTask()).isTrue();
    assertThat(settings.preferredWorkPose()).isEqualTo("TYPING");
    assertThat(settings.endSoundEnabled()).isTrue();
    assertThat(settings.masterMuted()).isFalse();
    assertThat(settings.createdAt()).isNotNull();
    assertThat(settings.lastModifiedAt()).isNotNull();
  }

  private long guestCount() {
    return jdbcTemplate.queryForObject("select count(*) from guest", Long.class);
  }

  private StoredGuest findGuestBySessionHash(String hash) {
    long guestId = jdbcTemplate.queryForObject("select guest_id from guest_session where token_hash = ?",
        Long.class, hash);
    return findGuest(guestId);
  }

  private StoredGuest findGuestByHash(String hash) {
    long guestId = jdbcTemplate.queryForObject("select guest_id from guest where auth_token_hash = ?",
        Long.class, hash);
    return findGuest(guestId);
  }

  private StoredGuest findGuest(long guestId) {
    return jdbcTemplate.queryForObject("""
        select guest_id, nickname, character_type, drink_type, auth_token_hash,
               last_seen_at, expires_at, created_at, last_modified_at
        from guest
        where guest_id = ?
        """, (resultSet, rowNumber) -> new StoredGuest(
        resultSet.getLong("guest_id"),
        resultSet.getString("nickname"),
        resultSet.getString("character_type"),
        resultSet.getString("drink_type"),
        resultSet.getString("auth_token_hash"),
        resultSet.getObject("last_seen_at", LocalDateTime.class),
        resultSet.getObject("expires_at", LocalDateTime.class),
        resultSet.getObject("created_at", LocalDateTime.class),
        resultSet.getObject("last_modified_at", LocalDateTime.class)
    ), guestId);
  }

  private void clearTestDatabase() throws SQLException {
    try (Connection connection = dataSource.getConnection()) {
      assertThat(connection.getMetaData().getURL()).startsWith("jdbc:h2:mem:");
    }
    guestSettingRepository.deleteAllInBatch();
    guestRepository.deleteAllInBatch();
  }

  private record StoredSettings(
      long guestId,
      int focusSeconds,
      int shortBreakSeconds,
      int longBreakSeconds,
      boolean autoTransition,
      boolean shareCurrentTask,
      String preferredWorkPose,
      boolean endSoundEnabled,
      boolean masterMuted,
      LocalDateTime createdAt,
      LocalDateTime lastModifiedAt) {
  }

  private record StoredGuest(
      long guestId,
      String nickname,
      String characterType,
      String drinkType,
      String authTokenHash,
      LocalDateTime lastSeenAt,
      LocalDateTime expiresAt,
      LocalDateTime createdAt,
      LocalDateTime lastModifiedAt) {
  }
}
