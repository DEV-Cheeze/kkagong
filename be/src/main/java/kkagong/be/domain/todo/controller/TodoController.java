package kkagong.be.domain.todo.controller;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.time.YearMonth;
import kkagong.be.domain.todo.dto.request.TodoCreateRequest;
import kkagong.be.domain.todo.dto.request.TodoMoveRequest;
import kkagong.be.domain.todo.dto.request.TodoOrderRequest;
import kkagong.be.domain.todo.dto.request.TodoSelectRequest;
import kkagong.be.domain.todo.dto.request.TodoUpdateRequest;
import kkagong.be.domain.todo.dto.response.TodoCompletionCalendarResponse;
import kkagong.be.domain.todo.dto.response.TodoCompletionListResponse;
import kkagong.be.domain.todo.dto.response.TodoCreateResponse;
import kkagong.be.domain.todo.dto.response.TodoItemResponse;
import kkagong.be.domain.todo.dto.response.TodoListResponse;
import kkagong.be.domain.todo.dto.response.TodoMoveResponse;
import kkagong.be.domain.todo.service.TodoCommandService;
import kkagong.be.domain.todo.service.TodoQueryService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/todos")
public class TodoController {

  private final TodoQueryService todoQueryService;
  private final TodoCommandService todoCommandService;

  @GetMapping
  public ApiResponse<TodoListResponse> getTodos(
      @AuthenticationPrincipal Long guestId,
      @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
      LocalDate date) {

    // 인증 정보의 게스트 ID로 지정된 날짜의 할 일을 조회한다.
    TodoListResponse response = todoQueryService.getTodos(guestId, date);
    return ApiResponse.ok(response);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<TodoCreateResponse> createTodo(
      @AuthenticationPrincipal Long guestId,
      @RequestBody @Valid TodoCreateRequest request) {

    // 인증된 게스트의 등록 요청을 처리하고 저장된 할 일의 ID를 반환한다.
    TodoCreateResponse response = todoCommandService.createTodo(guestId, request);
    return ApiResponse.create(response);
  }

  @PatchMapping("/{todoId}")
  public ApiResponse<TodoItemResponse> updateTodo(
      @AuthenticationPrincipal Long guestId,
      @PathVariable("todoId") Long todoId,
      @RequestBody @Valid TodoUpdateRequest request) {

    // 인증된 게스트의 할 일을 수정하고 저장된 상태를 반환한다.
    TodoItemResponse response = todoCommandService.updateTodo(guestId, todoId, request);
    return ApiResponse.ok(response);
  }

  @PatchMapping("/{todoId}/planned-date")
  public ApiResponse<TodoMoveResponse> movePlannedDate(
      @AuthenticationPrincipal Long guestId,
      @PathVariable("todoId") Long todoId,
      @RequestBody @Valid TodoMoveRequest request) {

    // 인증된 게스트의 할 일을 이동하고 저장된 계획 날짜를 반환한다.
    TodoMoveResponse response = todoCommandService.movePlannedDate(guestId, todoId, request);
    return ApiResponse.ok(response);
  }

  @PatchMapping("/order")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void moveTodoOrder(
      @AuthenticationPrincipal Long guestId,
      @RequestBody @Valid TodoOrderRequest request) {

    // 인증된 게스트의 일반 목록을 요청 배열의 순서대로 저장한다.
    todoCommandService.moveTodoOrder(guestId, request);
  }

  @PutMapping("/current")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void selectCurrentTodo(
      @AuthenticationPrincipal Long guestId,
      @RequestBody @Valid TodoSelectRequest request) {
    todoCommandService.selectCurrentTodo(guestId, request.todoId());
  }

  @DeleteMapping("/current")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void clearCurrentTodo(@AuthenticationPrincipal Long guestId) {
    todoCommandService.clearCurrentTodo(guestId);
  }

  @PutMapping("/{todoId}/completion")
  public ApiResponse<TodoItemResponse> completeTodo(
      @AuthenticationPrincipal Long guestId,
      @PathVariable("todoId") Long todoId) {
    TodoItemResponse response = todoCommandService.completeTodo(guestId, todoId);
    return ApiResponse.ok(response);
  }

  @DeleteMapping("/{todoId}/completion")
  public ApiResponse<TodoItemResponse> cancelTodoCompletion(
      @AuthenticationPrincipal Long guestId,
      @PathVariable("todoId") Long todoId) {
    TodoItemResponse response = todoCommandService.cancelTodoCompletion(guestId, todoId);
    return ApiResponse.ok(response);
  }

  @DeleteMapping("/{todoId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteTodo(
      @AuthenticationPrincipal Long guestId,
      @PathVariable("todoId") Long todoId) {
    todoCommandService.deleteTodo(guestId, todoId);
  }

  @GetMapping("/completion-records")
  public ApiResponse<TodoCompletionListResponse> getCompletionRecords(
      @RequestParam(name = "date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
      LocalDate date,
      @AuthenticationPrincipal Long guestId
  ){

    TodoCompletionListResponse response = todoQueryService.getCompletionRecords(guestId, date);

    return ApiResponse.ok(response);
  }

  @GetMapping("/completion-records/calendar")
  public ApiResponse<TodoCompletionCalendarResponse> getCompletionCalendar(
      @AuthenticationPrincipal Long guestId,
      @RequestParam(name = "month", required = false) @DateTimeFormat(pattern = "uuuu-MM")
      YearMonth month) {
    return ApiResponse.ok(todoQueryService.getCompletionCalendar(guestId, month));
  }
}
