package kkagong.be.domain.guest.repository;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class GuestLastAccessIpRepository {

  private final NamedParameterJdbcTemplate jdbc;

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void saveIfNewer(Long guestId, String ipAddress, Instant collectedAt) {
    // 존재하는 게스트 행을 잠그고 저장해 삭제와 IP 갱신의 순서를 보장한다.
    // 저장 시점에 게스트가 삭제됐으면 SELECT 결과가 없어 갱신하지 않는다.
    // 이미 기록된 IP는 수집 시각이 더 늦은 경우에만 교체한다.
    jdbc.update("""
        WITH existing_guest AS (
          SELECT guest_id FROM guest WHERE guest_id = :guestId FOR KEY SHARE
        )
        INSERT INTO guest_last_access_ip (guest_id, ip_address, collected_at)
        SELECT guest_id, CAST(:ipAddress AS inet), :collectedAt FROM existing_guest
        ON CONFLICT (guest_id) DO UPDATE
        SET ip_address = EXCLUDED.ip_address, collected_at = EXCLUDED.collected_at
        WHERE guest_last_access_ip.collected_at < EXCLUDED.collected_at
        """, Map.of("guestId", guestId, "ipAddress", ipAddress,
        "collectedAt", collectedAt.atOffset(ZoneOffset.UTC)));
  }

  @Transactional
  public void deleteCollectedThrough(Instant cutoff) {
    // 삭제문에서 현재 수집 시각을 검사해 정리 중 갱신된 IP를 보존한다.
    jdbc.update("""
        DELETE FROM guest_last_access_ip
        WHERE collected_at <= :cutoff
        """, Map.of("cutoff", cutoff.atOffset(ZoneOffset.UTC)));
  }
}
