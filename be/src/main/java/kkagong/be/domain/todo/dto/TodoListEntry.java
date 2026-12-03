package kkagong.be.domain.todo.dto;

import kkagong.be.domain.todo.entity.Todo;

public record TodoListEntry(Todo todo, boolean selected) {
}
