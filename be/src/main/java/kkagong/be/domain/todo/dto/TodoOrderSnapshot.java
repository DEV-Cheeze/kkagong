package kkagong.be.domain.todo.dto;

public record TodoOrderSnapshot(Long todoId, int sortOrder, Integer version) {
}
