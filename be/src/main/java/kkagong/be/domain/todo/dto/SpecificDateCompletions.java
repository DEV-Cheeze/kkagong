package kkagong.be.domain.todo.dto;

import java.time.Instant;
import java.time.LocalDateTime;

public record SpecificDateCompletions(

    Long todoId,
    String title,
    Instant completedAt

) {

}
