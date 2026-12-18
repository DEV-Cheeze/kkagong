package kkagong.be.global.stomp;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpSession;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class GuestStompMessageSender {

  private final SimpMessagingTemplate messagingTemplate;
  private final SimpUserRegistry userRegistry;

  public void sendToGuest(String guestName, String destination, Map<String, Object> event) {
    SimpUser user = userRegistry.getUser(guestName);
    if (user == null) {
      return;
    }

    // Spring Framework #37680 때문에 순서 보장 모드에서는 세션마다 새 메시지를 생성한다.
    // TODO: 수정 버전 적용 후 convertAndSendToUser(guestName, destination, event)로 복원한다.
    for (SimpSession session : user.getSessions()) {
      String sessionId = session.getId();
      SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
      headers.setSessionId(sessionId);
      headers.setLeaveMutable(true);
      messagingTemplate.convertAndSendToUser(
          sessionId, destination, event, headers.getMessageHeaders());
    }
  }
}
