CREATE TABLE notice (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title TEXT NOT NULL,
    body TEXT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    -- 게시를 내리거나 다시 게시해도 최초 게시 시각은 유지한다.
    first_published_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_modified_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT notice_title_not_blank CHECK (title ~ '[^[:space:]]'),
    CONSTRAINT notice_body_not_blank CHECK (body ~ '[^[:space:]]'),
    CONSTRAINT notice_status CHECK (status IN ('DRAFT', 'PUBLISHED')),
    CONSTRAINT notice_published_at_required CHECK (status = 'DRAFT' OR first_published_at IS NOT NULL)
);

-- 일반 목록에는 게시 공지만 최초 게시순으로 조회한다.
CREATE INDEX idx_notice_published_order ON notice (first_published_at DESC, id DESC)
    WHERE status = 'PUBLISHED';

CREATE TABLE notice_like (
    notice_id BIGINT NOT NULL REFERENCES notice(id) ON DELETE CASCADE,
    guest_id BIGINT NOT NULL REFERENCES guest(guest_id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- 같은 게스트가 같은 공지에 남길 수 있는 좋아요는 한 건이다.
    PRIMARY KEY (notice_id, guest_id)
);

-- 공통 게스트 삭제에서 이 게스트의 좋아요를 찾는 데 사용한다.
CREATE INDEX idx_notice_like_guest_id ON notice_like (guest_id);
