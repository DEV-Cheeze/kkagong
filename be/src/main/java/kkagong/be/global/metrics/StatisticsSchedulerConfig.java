package kkagong.be.global.metrics;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
public class StatisticsSchedulerConfig {

  @Bean
  public TaskScheduler adminStatisticsTaskScheduler() {
    // 표본 저장과 정리의 DB 대기를 타이머와 STOMP 작업에서 분리한다.
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setThreadNamePrefix("admin-statistics-");
    return scheduler;
  }
}
