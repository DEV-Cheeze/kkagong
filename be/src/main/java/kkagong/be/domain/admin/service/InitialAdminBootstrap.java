package kkagong.be.domain.admin.service;

import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InitialAdminBootstrap implements ApplicationRunner {

  private final OperatorAccountRepository operatorAccountRepository;
  private final PasswordEncoder passwordEncoder;
  private final String loginId;
  private final String password;

  public InitialAdminBootstrap(OperatorAccountRepository operatorAccountRepository,
      PasswordEncoder passwordEncoder,
      @Value("${kkagong.admin.bootstrap.login-id:}") String loginId,
      @Value("${kkagong.admin.bootstrap.password:}") String password) {
    this.operatorAccountRepository = operatorAccountRepository;
    this.passwordEncoder = passwordEncoder;
    this.loginId = loginId;
    this.password = password;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    // 자격 증명을 주입한 배포에서만 최초 등록을 시도한다.
    if (loginId.isBlank() && password.isBlank()) {
      return;
    }

    // 계정 저장이 실패하면 이 갱신도 롤백되어 다음 기동에서 다시 시도할 수 있다.
    if (operatorAccountRepository.claimInitialAdminRegistration() == 0) {
      return;
    }

    // 운영자가 미리 관리자 계정을 등록한 경우에도 최초 등록을 완료한다.
    if (operatorAccountRepository.existsByRole(OperatorRole.ADMIN)) {
      return;
    }

    if (loginId.isBlank() || password.isBlank()) {
      throw new IllegalStateException("최초 관리자 로그인 ID와 비밀번호를 함께 설정해야 합니다.");
    }

    // 비밀번호를 인코딩한 뒤 최초 관리자 계정을 저장한다.
    String passwordHash = passwordEncoder.encode(password);
    operatorAccountRepository.save(OperatorAccount.createInitialAdmin(loginId.strip(), passwordHash));
  }
}
