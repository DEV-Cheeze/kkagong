package kkagong.be.global.security;

import java.util.List;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import lombok.Getter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

@Getter
public final class OperatorPrincipal extends User {

  private final Long operatorId;
  private final OperatorRole role;
  private final long sessionVersion;

  public OperatorPrincipal(OperatorAccount account) {
    super(account.getLoginId(), account.getPasswordHash(),
        List.of(new SimpleGrantedAuthority("ROLE_" + account.getRole().name())));
    operatorId = account.getOperatorId();
    role = account.getRole();
    sessionVersion = account.getSessionVersion();
  }
}
