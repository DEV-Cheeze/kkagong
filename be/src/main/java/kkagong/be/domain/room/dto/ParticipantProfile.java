package kkagong.be.domain.room.dto;

import kkagong.be.domain.guest.enums.CharacterType;
import kkagong.be.domain.guest.enums.DrinkType;

public interface ParticipantProfile {

  Long getGuestId();

  String getNickname();

  CharacterType getCharacterType();

  DrinkType getDrinkType();

  int getFocusMinutes();

  String getCurrentTaskTitle();
}
