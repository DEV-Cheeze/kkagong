package kkagong.be.domain.guest.config;

import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
@Profile("postgresql")
public class GuestAccessIpConfig {

  @Bean(defaultCandidate = false)
  public ThreadPoolTaskExecutor guestAccessIpExecutor() {
    // IP 저장에는 별도 스레드 하나와 크기가 제한된 대기열을 사용한다.
    var executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(1);
    executor.setMaxPoolSize(1);
    executor.setQueueCapacity(256);
    executor.setThreadNamePrefix("guest-access-ip-");

    // 대기열이 가득 차면 리스너가 거절을 처리한다.
    executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
    return executor;
  }

  @Bean
  public TaskScheduler guestAccessIpCleanupTaskScheduler() {
    // IP 정리의 DB 대기를 게스트 만료 처리와 분리한다.
    var scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(1);
    scheduler.setThreadNamePrefix("guest-access-ip-cleanup-");
    return scheduler;
  }
}
