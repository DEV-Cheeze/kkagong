package kkagong.be.domain.notification.config;

import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
@Profile("postgresql")
public class GuestNotificationConfig {

  @Bean(defaultCandidate = false)
  public ThreadPoolTaskExecutor guestNotificationExecutor() {
    // 알림 저장은 별도 스레드로 처리하고, 대기열이 차면 요청 스레드에서 대신 실행하지 않는다.
    var executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(1);
    executor.setMaxPoolSize(1);
    executor.setQueueCapacity(256);
    executor.setThreadNamePrefix("guest-notification-");
    executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
    return executor;
  }

  @Bean
  public TaskScheduler guestSanctionExpirationTaskScheduler() {
    var scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(1);
    scheduler.setThreadNamePrefix("guest-sanction-expiration-");
    return scheduler;
  }

  @Bean
  public TaskScheduler guestNotificationCleanupTaskScheduler() {
    // 삭제 쿼리의 대기가 제재 만료 판정이나 타이머 실행을 지연시키지 않게 한다.
    var scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(1);
    scheduler.setThreadNamePrefix("guest-notification-cleanup-");
    return scheduler;
  }
}
