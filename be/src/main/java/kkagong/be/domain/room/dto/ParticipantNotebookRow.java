package kkagong.be.domain.room.dto;

import java.time.Instant;

public interface ParticipantNotebookRow extends ParticipantProfile {

  boolean getShareCurrentTask();

  boolean getShareTodayTasks();

  Long getTodoId();

  String getTodoTitle();

  Instant getCompletedAt();
}
