package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotNull;
import kkagong.be.domain.notice.enums.NoticeStatus;

public record AdminNoticeStatusRequest(
    @NotNull(message = "공지 게시 상태를 선택해 주세요.") NoticeStatus status
) {
}
