package kkagong.be.domain.todo.service;

import kkagong.be.domain.todo.dto.request.TodoCreateRequest;
import kkagong.be.domain.todo.dto.request.TodoMoveRequest;
import kkagong.be.domain.todo.dto.request.TodoOrderRequest;
import kkagong.be.domain.todo.dto.request.TodoUpdateRequest;
import kkagong.be.domain.todo.dto.response.TodoCreateResponse;
import kkagong.be.domain.todo.dto.response.TodoItemResponse;
import kkagong.be.domain.todo.dto.response.TodoMoveResponse;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;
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

  public TodoItemResponse updateTodo(Long guestId, Long todoId, TodoUpdateRequest request) {
    try{
      return todoWriter.updateDetails(guestId, todoId, request);
    } catch (OptimisticLockingFailureException e) {
      throw new ErrorException(ErrorCode.TODO_DETAILS_CONFLICT, e);
    }
  }

  public TodoMoveResponse movePlannedDate(Long guestId, Long todoId, TodoMoveRequest request) {
    try {
      // 등록과 같은 게스트 락을 잡고 별도 트랜잭션의 커밋·롤백까지 기다린다.
      return todoWriteExecutor.execute(guestId,
          () -> todoWriter.movePlannedDate(guestId, todoId, request.plannedDate()));
    } catch (OptimisticLockingFailureException e) {
      // 상세 수정과 날짜 이동이 같은 항목에서 겹치면 409로 응답한다.
      throw new ErrorException(ErrorCode.TODO_MOVE_CONFLICT, e);
    }
  }

  public void moveTodoOrder(Long guestId, TodoOrderRequest request) {
    // 등록·날짜 이동과 같은 게스트 락을 정렬 트랜잭션이 끝날 때까지 유지한다.
    todoWriteExecutor.execute(guestId, () -> {
      todoWriter.moveTodoOrder(guestId, request);
      return null;
    });
  }

  public void selectCurrentTodo(Long guestId, Long todoId) {
    // 소유권 검증부터 슬롯 변경 커밋까지 같은 게스트 락 안에서 처리한다.
    todoWriteExecutor.execute(guestId, () -> {
      todoWriter.selectCurrentTodo(guestId, todoId);
      return null;
    });
  }

  public void clearCurrentTodo(Long guestId) {
    // 선택과 해제가 같은 게스트 슬롯을 순차적으로 변경하도록 한다.
    todoWriteExecutor.execute(guestId, () -> {
      todoWriter.clearCurrentTodo(guestId);
      return null;
    });
  }

  public TodoItemResponse completeTodo(Long guestId, Long todoId) {
    try {
      // 선택과 같은 게스트 락을 잡고 완료 트랜잭션의 커밋·롤백까지 기다린다.
      return todoWriteExecutor.execute(guestId, () -> todoWriter.completeTodo(guestId, todoId));
    } catch (OptimisticLockingFailureException e) {
      throw new ErrorException(ErrorCode.TODO_COMPLETION_CONFLICT, e);
    }
  }

  public TodoItemResponse cancelTodoCompletion(Long guestId, Long todoId) {
    try {
      return todoWriteExecutor.execute(guestId,
          () -> todoWriter.cancelTodoCompletion(guestId, todoId));
    } catch (OptimisticLockingFailureException e) {
      throw new ErrorException(ErrorCode.TODO_COMPLETION_CONFLICT, e);
    }
  }

  public void deleteTodo(Long guestId, Long todoId) {
    try {
      // 현재 할 일 선택과 같은 게스트 락을 트랜잭션이 끝날 때까지 유지한다.
      todoWriteExecutor.execute(guestId, () -> {
        todoWriter.deleteTodo(guestId, todoId);
        return null;
      });
    } catch (OptimisticLockingFailureException e) {
      throw new ErrorException(ErrorCode.TODO_DELETE_CONFLICT, e);
    }
  }
}
