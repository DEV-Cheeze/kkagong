package kkagong.be.domain.admin.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
public class CaseEvidencePurgeConfig {

  @Bean
  public ThreadPoolTaskScheduler caseEvidencePurgeTaskScheduler() {
    // S3 호출이 타이머와 게스트 만료 스케줄러의 실행을 기다리게 하지 않도록 분리한다.
    var scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(1);
    scheduler.setThreadNamePrefix("case-evidence-purge-");
    return scheduler;
  }
}
