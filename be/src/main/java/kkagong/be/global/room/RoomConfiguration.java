package kkagong.be.global.room;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RoomConfiguration {

  @Bean
  public RoomSettings settings(){
    return new RoomSettings(RoomSettings.DEFAULT_SEAT_COUNT);
  }

}
