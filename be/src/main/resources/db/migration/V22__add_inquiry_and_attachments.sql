-- 계정이 삭제된 뒤에도 보관 대상 문의를 처리할 수 있도록 작성자와 담당자 연결을 해제한다.
CREATE TABLE inquiry (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    guest_id BIGINT REFERENCES guest(guest_id) ON DELETE SET NULL,
    assignee_operator_id BIGINT REFERENCES operator_account(id) ON DELETE SET NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'RECEIVED',
    title VARCHAR(80) NOT NULL,
    body VARCHAR(3000) NOT NULL,
    -- 게스트에게 공개할 답변과 운영 메모는 별도로 저장한다.
    public_answer TEXT,
    internal_memo TEXT,
    assigned_at TIMESTAMPTZ,
    answered_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_modified_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT inquiry_status CHECK (status IN ('RECEIVED', 'IN_PROGRESS', 'ANSWERED')),
    CONSTRAINT inquiry_title_not_blank CHECK (title ~ '[^[:space:]]'),
    CONSTRAINT inquiry_body_not_blank CHECK (body ~ '[^[:space:]]'),
    -- 진행된 문의는 운영 계정이 삭제돼도 기존 배정 시각을 보존한다.
    CONSTRAINT inquiry_assignment_state CHECK (
        (status = 'RECEIVED' AND assignee_operator_id IS NULL AND assigned_at IS NULL)
        OR (status IN ('IN_PROGRESS', 'ANSWERED') AND assigned_at IS NOT NULL)
    ),
    -- 완료 시각은 계정 삭제 후 보관 대상의 파기 기준에도 사용한다.
    CONSTRAINT inquiry_answer_state CHECK (
        (status = 'ANSWERED' AND answered_at IS NOT NULL
            AND public_answer IS NOT NULL AND public_answer ~ '[^[:space:]]')
        OR (status <> 'ANSWERED' AND answered_at IS NULL)
    )
);

-- 본인 문의 목록과 계정 삭제 시 참조 행을 조회한다.
CREATE INDEX idx_inquiry_guest_id ON inquiry (guest_id, id DESC);
CREATE INDEX idx_inquiry_assignee_operator_id ON inquiry (assignee_operator_id);

-- 비공개 S3의 객체 키와 다운로드에 필요한 파일 메타데이터를 문의에 연결한다.
CREATE TABLE inquiry_attachment (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    inquiry_id BIGINT NOT NULL REFERENCES inquiry(id) ON DELETE CASCADE,
    object_key TEXT NOT NULL UNIQUE,
    original_filename TEXT NOT NULL,
    content_type VARCHAR(16) NOT NULL,
    size_bytes BIGINT NOT NULL,
    attachment_order INTEGER NOT NULL,
    CONSTRAINT inquiry_attachment_content_type CHECK (content_type IN ('image/png', 'image/jpeg')),
    CONSTRAINT inquiry_attachment_size CHECK (size_bytes BETWEEN 1 AND 5242880),
    -- 문의마다 순번 1~3을 한 번씩 쓸 수 있어 첨부 3개와 합계 15 MiB를 보장한다.
    CONSTRAINT inquiry_attachment_order_range CHECK (attachment_order BETWEEN 1 AND 3),
    CONSTRAINT inquiry_attachment_order_unique UNIQUE (inquiry_id, attachment_order)
);
