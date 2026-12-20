package kkagong.be.domain.guest.repository;

import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class GuestIdentityRepository {

  private final JdbcTemplate jdbc;

  public List<String> findProvidersByGuestId(long guestId) {
    // 응답에 필요한 제공자 이름만 읽고 소셜 계정의 식별자는 조회하지 않는다.
    return jdbc.queryForList("""
        SELECT provider FROM guest_identity WHERE guest_id = ? ORDER BY provider
        """, String.class, guestId);
  }

  public Optional<Long> findGuestId(String provider, String issuer, String subject) {
    // V37의 issuer·subject UNIQUE로 인증된 소셜 계정에 연결된 게스트를 한 명만 조회한다.
    return jdbc.queryForList("""
        SELECT guest_id FROM guest_identity WHERE provider = ? AND issuer = ? AND subject = ?
        """, Long.class, provider, issuer, subject).stream().findFirst();
  }

  public boolean insertIfAbsent(long guestId, String provider, String issuer, String subject) {
    // 동일한 소셜 계정의 동시 연결은 DB의 UNIQUE 제약으로 한 건만 저장한다.
    return jdbc.update("""
        INSERT INTO guest_identity (guest_id, provider, issuer, subject) VALUES (?, ?, ?, ?)
        ON CONFLICT DO NOTHING
        """, guestId, provider, issuer, subject) == 1;
  }

  public boolean isLinked(long guestId, String provider, String issuer, String subject) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        SELECT EXISTS (
          SELECT 1 FROM guest_identity WHERE guest_id = ? AND provider = ? AND issuer = ? AND subject = ?
        )
        """, Boolean.class, guestId, provider, issuer, subject));
  }
}
