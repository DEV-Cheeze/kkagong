package kkagong.be.global.stomp;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

@Component
@RequiredArgsConstructor
public class RoomSubscriptionInterceptor implements ChannelInterceptor {

  private static final String ROOM_TOPIC_PREFIX = "/topic/rooms/";
  private final RoomManager roomManager;
  private final Map<String, Map<String, RoomParticipant>> subscriptionsBySession =
      new ConcurrentHashMap<>();

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    MessageHeaders headers = message.getHeaders();
    SimpMessageType type = SimpMessageHeaderAccessor.getMessageType(headers);
    String sessionId = SimpMessageHeaderAccessor.getSessionId(headers);
    String destination = SimpMessageHeaderAccessor.getDestination(headers);

    // 순서가 보장된 발송 큐에서 꺼낸 시점에 검사한다. 채널이 발송을 거부하면 큐는 다음 메시지로 진행한다.
    if (type == SimpMessageType.MESSAGE && isRoomTopic(destination)) {
      return hasCurrentRoomSubscription(headers, sessionId, destination) ? message : null;
    }
    if (sessionId == null) {
      return message;
    }

    // 인증된 세션이 연결될 때만 구독 목록을 만든다. 구독 요청으로 종료된 세션을 다시 만들 수 없다.
    if (type == SimpMessageType.CONNECT) {
      subscriptionsBySession.computeIfAbsent(sessionId,
          id -> GuestStompSessionRegistry.isRevoked(headers) ? null : new ConcurrentHashMap<>());
    } else if (type == SimpMessageType.UNSUBSCRIBE) {
      Map<String, RoomParticipant> subscriptions = subscriptionsBySession.get(sessionId);
      String subscriptionId = SimpMessageHeaderAccessor.getSubscriptionId(headers);
      if (subscriptions != null && subscriptionId != null) {
        subscriptions.remove(subscriptionId);
      }
    } else if (type == SimpMessageType.SUBSCRIBE && isRoomTopic(destination)) {
      registerRoomSubscription(headers, sessionId, destination);
    }
    return message;
  }

  private void registerRoomSubscription(MessageHeaders headers, String sessionId,
      String destination) {
    // 쿠키 인증으로 확정된 게스트의 현재 배정으로 정확한 방 목적지를 비교한다.
    if (!(SimpMessageHeaderAccessor.getUser(headers) instanceof Authentication authentication)
        || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof Long guestId)) {
      throw new AccessDeniedException("방 구독에는 게스트 인증이 필요합니다.");
    }
    RoomParticipant participant = roomManager.findParticipation(guestId)
        .filter(current -> destination.equals(ROOM_TOPIC_PREFIX + current.roomId()))
        .orElseThrow(() -> new AccessDeniedException("현재 배정된 방만 구독할 수 있습니다."));

    // 발송 시 수신 세션과 구독 ID로 이 참여를 찾는다. 구독 ID 재사용으로 기존 참여를 덮지 않는다.
    Map<String, RoomParticipant> subscriptions = subscriptionsBySession.get(sessionId);
    String subscriptionId = SimpMessageHeaderAccessor.getSubscriptionId(headers);
    if (subscriptions == null || subscriptionId == null || subscriptionId.isBlank()
        || subscriptions.putIfAbsent(subscriptionId, participant) != null) {
      throw new AccessDeniedException("유효한 방 구독을 등록할 수 없습니다.");
    }
  }

  private boolean hasCurrentRoomSubscription(MessageHeaders headers, String sessionId,
      String destination) {
    // 전송 대기 중에 퇴장해도 차단하도록 수신자에게 보내기 직전에 참여 ID를 다시 확인한다.
    String subscriptionId = SimpMessageHeaderAccessor.getSubscriptionId(headers);
    if (sessionId == null || subscriptionId == null) {
      return false;
    }
    Map<String, RoomParticipant> subscriptions = subscriptionsBySession.get(sessionId);
    RoomParticipant subscribed = subscriptions == null ? null : subscriptions.get(subscriptionId);
    if (subscribed == null || !destination.equals(ROOM_TOPIC_PREFIX + subscribed.roomId())) {
      return false;
    }
    // 같은 방에 재입장해도 새 참여 ID를 받으므로 이전 참여에 묶인 구독은 무효다.
    return roomManager.findParticipation(subscribed.guestId())
        .filter(current -> current.roomId() == subscribed.roomId()
            && current.participationId().equals(subscribed.participationId()))
        .isPresent();
  }

  private boolean isRoomTopic(String destination) {
    return destination != null && destination.startsWith(ROOM_TOPIC_PREFIX);
  }

  @EventListener
  public void onDisconnect(SessionDisconnectEvent event) {
    // 정상 종료와 연결 끊김 모두 해당 세션의 구독 기록을 정리한다.
    removeSubscriptions(event.getSessionId());
  }

  void removeSubscriptions(String sessionId) {
    subscriptionsBySession.remove(sessionId);
  }
}
