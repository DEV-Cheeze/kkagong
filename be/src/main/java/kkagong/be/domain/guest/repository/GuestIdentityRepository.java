package kkagong.be.domain.guest.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class GuestIdentityRepository {

  private final JdbcTemplate jdbc;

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
