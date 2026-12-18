package kkagong.be.domain.todo.dto.response;

import java.time.LocalDate;
import java.util.List;
import kkagong.be.domain.todo.dto.SpecificDateCompletions;

public record TodoCompletionListResponse(

    LocalDate date,
    List<SpecificDateCompletions> records
) {



}
