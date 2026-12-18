package kkagong.be.domain.admin.dto.response;

import java.time.Instant;

public record ManagerInvitationResponse(String code, Instant expiresAt) {

  @Override
  public String toString() {
    return "ManagerInvitationResponse[expiresAt=" + expiresAt + "]";
  }
}
