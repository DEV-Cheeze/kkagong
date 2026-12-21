package kkagong.be.domain.guest.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.dto.GuestSettings;

public record GuestMeResponse(

    GuestProfile guestProfile,
    GuestSettings guestSettings,
    String userId,
    String coffeeName,
    List<String> linkedProviders

) {

  @JsonProperty("socialLinked")
  public boolean socialLinked() {
    return !linkedProviders.isEmpty();
  }
}
