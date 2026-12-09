package kkagong.be.global.stomp;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.security.messaging.access.intercept.AuthorizationChannelInterceptor;
import org.springframework.security.messaging.access.intercept.MessageMatcherDelegatingAuthorizationManager;
import org.springframework.security.messaging.context.SecurityContextChannelInterceptor;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class StompWebSocketConfig
    implements WebSocketMessageBrokerConfigurer {

  private final RoomSubscriptionInterceptor roomSubscriptions;

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) { //STOMP 연결 엔드포인트 설정
    registry.addEndpoint("/ws-stomp");

    registry.setPreserveReceiveOrder(true); //메시지 처리 순서 유지 true
  }

  @Override
  public void configureMessageBroker(MessageBrokerRegistry registry) {
    registry.setApplicationDestinationPrefixes("/app"); //STOMP 컨트롤러에서 처리할 Prefix 설정

    registry.enableSimpleBroker("/topic", "/queue"); //브로커 활성화 Prefix
    // 서버에서 발행한 순서대로 각 WebSocket 세션에 전달한다.
    registry.setPreservePublishOrder(true);
  }

  @Override
  public void configureClientInboundChannel(ChannelRegistration registration) {
    var authorization = MessageMatcherDelegatingAuthorizationManager.builder()
        .nullDestMatcher().authenticated()
        .simpSubscribeDestMatchers(
            "/user/queue/timer", "/user/queue/room-assigned",
            "/user/queue/room-membership", "/topic/rooms/*").authenticated()
        // 방 토픽은 서버에서 발행한다. 클라이언트에는 개인 타이머와 방 입장 명령을 허용한다.
        .simpMessageDestMatchers(
            "/app/timer/test", "/app/rooms/join", "/app/rooms/leave").authenticated()
        .anyMessage().denyAll()
        .build();

    registration.interceptors(
        new SecurityContextChannelInterceptor(),
        new AuthorizationChannelInterceptor(authorization),
        roomSubscriptions // 기본 인증을 거친 구독에서 현재 방 배정을 확인한다.
    );
  }

  @Override
  public void configureClientOutboundChannel(ChannelRegistration registration) {
    // 이미 승인된 구독도 각 메시지가 수신 세션에 전달되기 직전에 다시 검사한다.
    registration.interceptors(roomSubscriptions);
  }
}
