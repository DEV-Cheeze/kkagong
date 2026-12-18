package kkagong.be.domain.admin.dto.response;

import kkagong.be.domain.admin.enums.GuestRole;

public record AdminGuestRoleResponse(Long guestId, GuestRole role) {
}
