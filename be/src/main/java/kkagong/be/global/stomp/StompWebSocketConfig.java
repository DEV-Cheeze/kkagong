package kkagong.be.global.stomp;

import java.util.Map;
import kkagong.be.global.security.GuestAuthenticationFilter;
import kkagong.be.global.security.GuestIpBlockFilter;
import kkagong.be.global.security.GuestIpBlockFilter.StompClientIp;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.support.ExecutorChannelInterceptor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.messaging.access.intercept.AuthorizationChannelInterceptor;
import org.springframework.security.messaging.access.intercept.MessageMatcherDelegatingAuthorizationManager;
import org.springframework.security.messaging.context.SecurityContextChannelInterceptor;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.server.HandshakeInterceptor;

@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class StompWebSocketConfig
    implements WebSocketMessageBrokerConfigurer {

  private static final long HEARTBEAT_INTERVAL_MS = 20_000;

  private final RoomSubscriptionInterceptor roomSubscriptions;
  private final GuestStompSessionRegistry guestSessions;

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) { //STOMP 연결 엔드포인트 설정
    registry.addEndpoint("/ws-stomp").addInterceptors(new HandshakeInterceptor() {
      @Override
      public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
          WebSocketHandler handler, Map<String, Object> attributes) {
        // HTTP 단계에서 검증한 로그인 세션을 이 WebSocket 연결의 인증 기준으로 넘긴다.
        String sessionIdAttribute = GuestAuthenticationFilter.GUEST_SESSION_ID_ATTRIBUTE;
        if (!(request instanceof ServletServerHttpRequest servletRequest)
            || !(servletRequest.getServletRequest().getAttribute(sessionIdAttribute) instanceof Long sessionId)) {
          response.setStatusCode(HttpStatus.UNAUTHORIZED);
          return false;
        }
        attributes.put(sessionIdAttribute, sessionId);

        // 필터가 판정한 IP와 검사 당시의 최신 차단 ID를 이 WebSocket 세션에 보관한다.
        if (servletRequest.getServletRequest().getAttribute(GuestIpBlockFilter.CLIENT_IP_ATTRIBUTE)
            instanceof StompClientIp clientIp) {
          attributes.put(GuestIpBlockFilter.CLIENT_IP_ATTRIBUTE, clientIp);
        }
        return true;
      }

      @Override
      public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
          WebSocketHandler handler, Exception exception) {
      }
    }).setAllowedOrigins("https://kkagong.kro.kr");

    registry.setPreserveReceiveOrder(true); //메시지 처리 순서 유지 true
  }

  @Override
  public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
    // 게스트 삭제와 IP 차단 때 실제 소켓을 닫을 수 있도록 연결의 수명주기를 추적한다.
    registration.addDecoratorFactory(handler -> new WebSocketHandlerDecorator(handler) {
      @Override
      public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        super.afterConnectionEstablished(session);
        guestSessions.registerSocket(session);
      }

      @Override
      public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        try {
          super.afterConnectionClosed(session, status);
        } finally {
          guestSessions.unregisterSocket(session);
        }
      }
    });
  }

  @Override
  public void configureMessageBroker(MessageBrokerRegistry registry) {
    registry.setApplicationDestinationPrefixes("/app"); //STOMP 컨트롤러에서 처리할 Prefix 설정

    // 서버와 클라이언트가 하트비트를 협상한다. 브로커의 수신 여유 3배도 60초보다 짧아지지 않는다.
    registry.enableSimpleBroker("/topic", "/queue")
        .setTaskScheduler(stompHeartbeatTaskScheduler())
        .setHeartbeatValue(new long[] {HEARTBEAT_INTERVAL_MS, HEARTBEAT_INTERVAL_MS});
    // 서버에서 발행한 순서대로 각 WebSocket 세션에 전달한다.
    registry.setPreservePublishOrder(true);
  }

  @Bean
  public TaskScheduler stompHeartbeatTaskScheduler() {
    // 하트비트와 무응답 검사는 기존 타이머 종료 예약 스레드와 분리한다.
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setThreadNamePrefix("stomp-heartbeat-");
    return scheduler;
  }

  @Bean
  public TaskScheduler stompAuthenticationTaskScheduler() {
    // DB 조회가 지연돼도 브로커 하트비트와 무응답 처리는 계속 실행한다.
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setThreadNamePrefix("stomp-session-auth-");
    return scheduler;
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
        roomSubscriptions, // 기본 인증을 거친 구독에서 현재 방 배정을 확인한다.
        guestSessions // 인가된 프레임을 정상 신호로 기록한다.
    );
  }

  @Override
  public void configureClientOutboundChannel(ChannelRegistration registration) {
    // 이미 승인된 구독도 각 메시지가 수신 세션에 전달되기 직전에 다시 검사한다.
    registration.interceptors(new ExecutorChannelInterceptor() {
      @Override
      public Message<?> preSend(Message<?> message, MessageChannel channel) {
        String sessionId = SimpMessageHeaderAccessor.getSessionId(message.getHeaders());
        if (guestSessions.isRevokedSocket(sessionId)) {
          return null;
        }
        // 이미 열린 구독도 실제 통지 시점의 인증 만료 여부를 확인한다.
        SimpMessageType type = SimpMessageHeaderAccessor.getMessageType(message.getHeaders());
        if (sessionId != null && type == SimpMessageType.MESSAGE
            && !guestSessions.hasValidSocketAuthentication(sessionId)) {
          return null;
        }
        return message;
      }

      @Override
      public Message<?> beforeHandle(Message<?> message, MessageChannel channel, MessageHandler handler) {
        return preSend(message, channel);
      }
    }, roomSubscriptions);
  }
}
