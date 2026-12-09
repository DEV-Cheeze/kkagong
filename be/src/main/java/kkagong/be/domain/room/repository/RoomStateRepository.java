package kkagong.be.domain.room.repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.room.dto.ParticipantProfile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface RoomStateRepository extends Repository<Guest, Long> {

  // 방 참여자의 공개 필드만 조회한다. 공개 ON인 게스트의 본인 미완료 항목만 제목을 조인한다.
  @Query("""
      SELECT g.guestId AS guestId, g.nickname AS nickname, g.characterType AS characterType,
          g.drinkType AS drinkType, COALESCE(s.focusMinutes, 25) AS focusMinutes,
          t.title AS currentTaskTitle
      FROM Guest g
      LEFT JOIN g.guestSetting s
      LEFT JOIN Todo t ON t.todoId = g.currentTodoId AND t.guest = g
          AND t.completedAt IS NULL AND s.shareCurrentTask = true
      WHERE g.guestId IN :guestIds
      """)
  List<ParticipantProfile> findParticipantProfiles(@Param("guestIds") Set<Long> guestIds);

  // 프로필 변경 통지에는 해당 게스트의 공개 프로필 필드만 조회한다.
  @Query("""
      SELECT new kkagong.be.domain.guest.dto.GuestProfile(g.nickname, g.characterType, g.drinkType)
      FROM Guest g
      WHERE g.guestId = :guestId
      """)
  Optional<GuestProfile> findPublicProfile(@Param("guestId") long guestId);

}
