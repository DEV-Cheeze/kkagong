package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import kkagong.be.domain.admin.enums.GuestRole;

public record AdminGuestRoleRequest(
    @NotNull(message = "변경할 역할을 입력해 주세요.")
    GuestRole role,
    @NotBlank(message = "역할 변경 사유를 입력해 주세요.")
    String reason
) {
}
