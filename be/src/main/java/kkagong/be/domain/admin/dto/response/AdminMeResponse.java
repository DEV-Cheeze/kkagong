package kkagong.be.domain.admin.dto.response;

import kkagong.be.domain.admin.enums.OperatorRole;

public record AdminMeResponse(Long operatorId, OperatorRole role) {
}
