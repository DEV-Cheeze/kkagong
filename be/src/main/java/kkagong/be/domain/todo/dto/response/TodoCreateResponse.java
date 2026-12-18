package kkagong.be.domain.todo.dto.response;

// 신규 등록과 재요청에 같은 형태로 할 일 식별자를 반환한다.
public record TodoCreateResponse(Long todoId) {
}
