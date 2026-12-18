package kkagong.be.domain.guest.repository;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import kkagong.be.domain.guest.dto.MaskedGuestAccessIp;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile("postgresql")
@RequiredArgsConstructor
public class GuestLastAccessIpRepository {

  private static final Duration IP_RETENTION = Duration.ofDays(30);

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

  public Optional<MaskedGuestAccessIp> findCurrentMaskedIp(Long guestId, Instant now) {
    // IPv4는 /24, IPv6는 /48까지 표시하도록 DB에서 하위 비트를 가린다.
    // 정확히 30일이 된 행은 만료이므로 기준 시각보다 최근에 수집한 IP만 조회한다.
    return jdbc.query("""
        SELECT CAST(network(set_masklen(ip_address,
            CASE family(ip_address) WHEN 4 THEN 24 ELSE 48 END)) AS text) AS masked_ip,
            collected_at
        FROM guest_last_access_ip
        WHERE guest_id = :guestId AND collected_at > :cutoff
        """, Map.of("guestId", guestId, "cutoff", expirationCutoff(now)),
        (row, index) -> new MaskedGuestAccessIp(row.getString("masked_ip"),
            row.getObject("collected_at", OffsetDateTime.class).toInstant()))
        .stream().findFirst();
  }

  public Optional<RawAccessIp> findCurrentIpForReveal(Long guestId, Instant now) {
    // 유효한 IP 행을 공유 잠금으로 읽어 감사 기록이 커밋될 때까지 갱신·삭제를 기다리게 한다.
    return jdbc.query("""
        SELECT host(ip_address) AS ip_address, collected_at
        FROM guest_last_access_ip
        WHERE guest_id = :guestId AND collected_at > :cutoff
        FOR SHARE
        """, Map.of("guestId", guestId, "cutoff", expirationCutoff(now)),
        (row, index) -> new RawAccessIp(row.getString("ip_address"),
            row.getObject("collected_at", OffsetDateTime.class).toInstant()))
        .stream().findFirst();
  }

  @Transactional
  public void deleteExpired(Instant now) {
    // 삭제문에서 현재 수집 시각을 검사해 정리 중 갱신된 IP를 보존한다.
    jdbc.update("""
        DELETE FROM guest_last_access_ip
        WHERE collected_at <= :cutoff
        """, Map.of("cutoff", expirationCutoff(now)));
  }

  private static OffsetDateTime expirationCutoff(Instant now) {
    // 조회와 삭제에 같은 30일 기준과 PostgreSQL의 마이크로초 정밀도를 적용한다.
    return now.minus(IP_RETENTION).truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
  }

  public record RawAccessIp(String ipAddress, Instant collectedAt) {
  }
}
