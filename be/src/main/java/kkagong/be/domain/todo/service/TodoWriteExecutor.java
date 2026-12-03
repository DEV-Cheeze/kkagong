package kkagong.be.domain.todo.service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import org.springframework.stereotype.Component;

@Component
public class TodoWriteExecutor {

  private static final long LOCK_WAIT_SECONDS = 1L;

  private final ConcurrentMap<Long, ReentrantLock> locksByGuestId = new ConcurrentHashMap<>();

  // 트랜잭션 밖에서 호출하고, change에서 별도 Spring 빈의 @Transactional 메서드를 호출한다.
  public <T> T execute(Long guestId, Supplier<T> change) {
    // 게스트별 락을 맵에 보관해 후속 요청에서도 같은 객체를 재사용한다.
    ReentrantLock lock = locksByGuestId.computeIfAbsent(guestId, id -> new ReentrantLock());

    acquireLock(lock);
    try {
      return change.get();
    } finally {
      // 변경 호출이 완료되면 후속 요청에 락을 넘긴다.
      lock.unlock();
    }
  }

  private void acquireLock(ReentrantLock lock) {
    try {
      // 대기 한도를 넘긴 요청은 변경 작업을 호출하기 전에 실패 처리한다.
      if (!lock.tryLock(LOCK_WAIT_SECONDS, TimeUnit.SECONDS)) {
        throw new ErrorException(ErrorCode.TODO_LOCK_TIMEOUT);
      }
    } catch (InterruptedException e) {
      // 대기 중 인터럽트가 발생하면 상태를 복원하고 요청을 중단한다.
      Thread.currentThread().interrupt();
      throw new ErrorException(ErrorCode.INTERNAL_SERVER_ERROR, e);
    }
  }
}
