package kkagong.be.domain.inquiry.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import kkagong.be.domain.inquiry.dto.response.InquiryListResponse.InquiryItem;
import kkagong.be.domain.inquiry.enums.InquiryStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class InquiryQueryRepository {

  private final NamedParameterJdbcTemplate jdbc;

  public Page<InquiryItem> findOwnedInquiries(long guestId, Pageable pageable) {
    // 본인 문의의 요약만 ID 내림차순으로 읽는다. V22의 게스트·문의 ID 인덱스를 사용한다.
    var inquiries = jdbc.query("""
        SELECT id, title, status, created_at
        FROM inquiry
        WHERE guest_id = :guestId
        ORDER BY id DESC
        LIMIT :limit OFFSET :offset
        """, Map.of("guestId", guestId, "limit", pageable.getPageSize(), "offset", pageable.getOffset()),
        (row, index) -> new InquiryItem(row.getLong("id"), row.getString("title"),
            InquiryStatus.valueOf(row.getString("status")),
            row.getObject("created_at", OffsetDateTime.class).toInstant()));

    // 전체 건수가 필요한 페이지에서만 같은 게스트의 문의를 센다.
    return PageableExecutionUtils.getPage(inquiries, pageable,
        () -> jdbc.queryForObject("SELECT count(*) FROM inquiry WHERE guest_id = :guestId",
            Map.of("guestId", guestId), Long.class));
  }

  public Optional<InquiryDetailRow> findOwnedInquiry(long guestId, long inquiryId) {
    // 문의 ID와 작성자가 모두 일치하는 행에서 게스트가 볼 수 있는 컬럼만 읽는다.
    return jdbc.query("""
        SELECT id, title, body, status, created_at,
            CASE WHEN status = 'ANSWERED' THEN public_answer END AS public_answer,
            CASE WHEN status = 'ANSWERED' THEN answered_at END AS answered_at
        FROM inquiry
        WHERE id = :inquiryId AND guest_id = :guestId
        """, Map.of("inquiryId", inquiryId, "guestId", guestId), (row, index) -> {
      // TIMESTAMPTZ 값을 Instant로 읽어 두 시각을 UTC로 반환할 수 있게 한다.
      OffsetDateTime answeredAt = row.getObject("answered_at", OffsetDateTime.class);
      return new InquiryDetailRow(row.getLong("id"), row.getString("title"), row.getString("body"),
          InquiryStatus.valueOf(row.getString("status")), row.getObject("created_at", OffsetDateTime.class).toInstant(),
          row.getString("public_answer"), answeredAt == null ? null : answeredAt.toInstant());
    }).stream().findFirst();
  }

  public record InquiryDetailRow(
      long inquiryId,
      String title,
      String body,
      InquiryStatus status,
      Instant createdAt,
      String publicAnswer,
      Instant answeredAt
  ) {
  }
}
