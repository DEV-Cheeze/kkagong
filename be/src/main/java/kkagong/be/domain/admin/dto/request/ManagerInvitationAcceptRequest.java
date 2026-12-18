package kkagong.be.domain.admin.dto.request;

public record ManagerInvitationAcceptRequest(String code, String loginId, String password) {

  public ManagerInvitationAcceptRequest {
    if (loginId != null) {
      loginId = loginId.strip();
    }
  }

  @Override
  public String toString() {
    return "ManagerInvitationAcceptRequest";
  }
}
