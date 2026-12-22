package kkagong.be.domain.room.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.room.dto.ParticipantNotebookRow;
import kkagong.be.domain.room.dto.ParticipantProfile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface RoomStateRepository extends Repository<Guest, Long> {

  // 방 참여자의 공개 필드만 조회한다. 공개 ON인 게스트의 본인 미완료 항목만 제목을 조인한다.
  @Query("""
      SELECT g.guestId AS guestId, g.nickname AS nickname, g.characterType AS characterType,
          g.drinkType AS drinkType, COALESCE(s.focusSeconds, 1500) AS focusSeconds,
          t.title AS currentTaskTitle
      FROM Guest g
      LEFT JOIN g.guestSetting s
      LEFT JOIN Todo t ON t.todoId = g.currentTodoId AND t.guest = g
          AND t.completedAt IS NULL AND s.shareCurrentTask = true
      WHERE g.guestId IN :guestIds
      """)
  List<ParticipantProfile> findParticipantProfiles(@Param("guestIds") Set<Long> guestIds);

  // 같은 쿼리에서 공개 설정을 적용하고, 선택된 현재 할 일은 오늘 목록과 분리한다.
  @Query("""
      SELECT g.guestId AS guestId, g.nickname AS nickname, g.characterType AS characterType,
          g.drinkType AS drinkType, COALESCE(s.focusSeconds, 1500) AS focusSeconds,
          COALESCE(s.shareCurrentTask, false) AS shareCurrentTask, currentTask.title AS currentTaskTitle,
          COALESCE(s.shareTodayTasks, false) AS shareTodayTasks,
          item.todoId AS todoId, item.title AS todoTitle, item.completedAt AS completedAt
      FROM Guest g
      LEFT JOIN g.guestSetting s
      LEFT JOIN Todo currentTask ON currentTask.todoId = g.currentTodoId AND currentTask.guest = g
          AND currentTask.completedAt IS NULL AND s.shareCurrentTask = true
      LEFT JOIN Todo item ON item.guest = g AND item.plannedDate = :today AND s.shareTodayTasks = true
          AND (g.currentTodoId IS NULL OR item.todoId <> g.currentTodoId OR item.completedAt IS NOT NULL)
      WHERE g.guestId = :guestId
      ORDER BY item.sortOrder ASC, item.todoId ASC
      """)
  List<ParticipantNotebookRow> findParticipantNotebook(@Param("guestId") long guestId,
      @Param("today") LocalDate today);

  // 프로필 변경 통지에는 해당 게스트의 공개 프로필 필드만 조회한다.
  @Query("""
      SELECT new kkagong.be.domain.guest.dto.GuestProfile(g.nickname, g.characterType, g.drinkType)
      FROM Guest g
      WHERE g.guestId = :guestId
      """)
  Optional<GuestProfile> findPublicProfile(@Param("guestId") long guestId);

  @Query("""
      SELECT s.shareCurrentTask AS shareCurrentTask, s.shareTodayTasks AS shareTodayTasks
      FROM GuestSetting s
      WHERE s.guestId = :guestId
      """)
  Optional<TaskSharing> findTaskSharing(@Param("guestId") long guestId);

  interface TaskSharing {

    boolean getShareCurrentTask();

    boolean getShareTodayTasks();
  }

}
