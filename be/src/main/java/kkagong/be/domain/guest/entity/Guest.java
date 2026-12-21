package kkagong.be.domain.guest.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import kkagong.be.domain.guest.enums.CharacterType;
import kkagong.be.domain.guest.enums.DrinkType;
import kkagong.be.global.entity.BaseEntity;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@Table(name = "guest")
@DynamicUpdate // 프로필 수정과 현재 할 일 변경이 겹쳐도 각각 바뀐 컬럼만 갱신한다.
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Guest extends BaseEntity {

  public static final String DEFAULT_NICKNAME = "까공이";

  @Id
  @SequenceGenerator(name = "guestIdGenerator",
      sequenceName = "guest_seq")
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "guestIdGenerator")
  @Column(name = "guestId")
  private Long guestId;

  @OneToOne(fetch = FetchType.LAZY, mappedBy = "guest")
  private GuestSetting guestSetting;

  @OneToMany(fetch = FetchType.LAZY, mappedBy = "guest")
  private List<GuestSoundSetting> guestSoundSettings = new ArrayList<>();

  // V40 이전에 발급된 토큰의 해시만 기존 게스트 행에 남는다.
  @Column(name = "auth_token_hash", unique = true)
  private String authTokenHash;

  @Column(name = "nickname", nullable = false)
  private String nickname;

  @Enumerated(EnumType.STRING)
  @Column(name = "character_type", nullable = false)
  private CharacterType characterType;

  @Enumerated(EnumType.STRING)
  @Column(name = "drink_type", nullable = false)
  private DrinkType drinkType;

  @Column(name = "current_todo_id")
  private Long currentTodoId;

  @Column(name = "last_seen_at")
  private LocalDateTime lastSeenAt = LocalDateTime.now();

  @Column(name = "expires_at")
  private LocalDateTime expiresAt;

  @Builder
  public Guest(String nickname, CharacterType characterType, DrinkType drinkType) {
    this.nickname = nickname;
    this.characterType = characterType;
    this.drinkType = drinkType;
    this.expiresAt = lastSeenAt.plusDays(30);
  }


  public static Guest create(CharacterType characterType, String nickname, DrinkType drinkType){

    characterType = characterType != null ? characterType : CharacterType.Default_Male;
    // 첫 가입에서 닉네임을 고르지 않으면 초기화와 같은 기본 이름을 사용한다.
    nickname = (nickname == null || nickname.isBlank()) ? DEFAULT_NICKNAME : validateNickname(nickname);
    drinkType = drinkType != null ? drinkType : DrinkType.Americano_ICE;

    return Guest.builder()
        .characterType(characterType)
        .nickname(nickname)
        .drinkType(drinkType)
        .build();
  }

  public void assignToken(String authTokenHash) {
    this.authTokenHash = authTokenHash;
  }

  public void extendRetentionTo(LocalDateTime requestedExpiresAt) {
    // DB에 저장되는 마이크로초 단위로 비교해 실제 만료 시각이 늘어난 경우만 반영한다.
    LocalDateTime newExpiresAt = requestedExpiresAt.truncatedTo(ChronoUnit.MICROS);
    if (!newExpiresAt.isAfter(expiresAt)) {
      throw new ErrorException(ErrorCode.INVALID_GUEST_RETENTION_EXTENSION);
    }
    this.expiresAt = newExpiresAt;
  }

  private static String validateNickname(String nickname) {
    // 가입과 닉네임 변경에 같은 공백 제거·길이 검사를 적용한다.
    if (nickname == null || nickname.isBlank()) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    String normalized = nickname.strip();
    if (normalized.length() > 12) {
      throw new ErrorException(ErrorCode.NICKNAME_TOO_LONG);
    }
    return normalized;
  }

  public void changeNickname(String nickname) {
    this.nickname = validateNickname(nickname);
  }

  public void updateGuestInfo(CharacterType characterType, String nickname, DrinkType drinkType){
    if (nickname != null && !nickname.isBlank()) {
      changeNickname(nickname);
    }
    this.characterType = characterType != null ? characterType : this.characterType;
    this.drinkType = drinkType != null ? drinkType : this.drinkType;
  }

  public void selectCurrentTodo(Long todoId) {
    this.currentTodoId = todoId;
  }

  public void clearCurrentTodo() {
    this.currentTodoId = null;
  }

  


}
