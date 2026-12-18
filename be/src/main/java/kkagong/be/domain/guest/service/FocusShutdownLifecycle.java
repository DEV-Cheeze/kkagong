package kkagong.be.domain.guest.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class FocusShutdownLifecycle implements SmartLifecycle {

  private final FocusSettlementScheduler scheduler;
  private volatile boolean running;

  @Override
  public void start() {
    running = true;
  }

  @Override
  public boolean isRunning() {
    return running;
  }

  @Override
  public int getPhase() {
    // 웹 서버와 스케줄러의 정지 단계 뒤, DB 리소스가 닫히기 전에 저장한다.
    return 0;
  }

  @Override
  public void stop() {
    try {
      scheduler.flushOnShutdown();
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      log.warn("종료 중 집중시간 저장 대기 중단", exception);
    } finally {
      running = false;
    }
  }
}
