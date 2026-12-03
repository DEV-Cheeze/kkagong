package kkagong.be.domain.todo.service;

import kkagong.be.domain.todo.dto.request.TodoCreateRequest;
import kkagong.be.domain.todo.dto.response.TodoCreateResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TodoCommandService {

  private final TodoWriteExecutor todoWriteExecutor;
  private final TodoWriter todoWriter;

  public TodoCreateResponse createTodo(Long guestId, TodoCreateRequest request) {
    // 게스트 락을 잡은 뒤 별도 빈을 호출한다. 커밋·롤백이 끝난 뒤 락이 풀린다.
    return todoWriteExecutor.execute(guestId, () -> todoWriter.createTodo(guestId, request));
  }
}
