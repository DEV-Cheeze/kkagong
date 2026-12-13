package kkagong.be.global.security;

import kkagong.be.domain.admin.event.OperatorRoleChanged;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class OperatorSessionRegistry extends SessionRegistryImpl {

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void expirePreviousSessions(OperatorRoleChanged event) {
    // 권한 변경이 확정되면 대상의 이전 버전 세션만 만료한다.
    getAllPrincipals().stream()
        .flatMap(principal -> getAllSessions(principal, false).stream())
        .filter(session -> session.getPrincipal() instanceof OperatorPrincipal operator
            && operator.getOperatorId().equals(event.operatorId())
            && operator.getSessionVersion() < event.sessionVersion())
        .forEach(SessionInformation::expireNow);
  }
}
