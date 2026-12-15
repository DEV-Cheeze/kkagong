-- 문의나 운영 계정이 삭제돼도 재배정 당시의 식별자를 보존한다.
CREATE TABLE inquiry_reassignment_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    inquiry_id BIGINT NOT NULL,
    actor_operator_id BIGINT NOT NULL,
    previous_assignee_operator_id BIGINT,
    new_assignee_operator_id BIGINT NOT NULL,
    reason TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT inquiry_reassignment_reason_not_blank CHECK (reason ~ '[^[:space:]]'),
    CONSTRAINT inquiry_reassignment_assignee_changed CHECK (
        previous_assignee_operator_id IS DISTINCT FROM new_assignee_operator_id
    )
);
