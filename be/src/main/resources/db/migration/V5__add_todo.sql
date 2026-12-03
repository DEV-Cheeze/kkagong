CREATE TABLE todo (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, -- DB가 발급하는 할 일 식별자(todoId)
  guest_id BIGINT NOT NULL REFERENCES guest(guest_id) ON DELETE CASCADE, -- 할 일의 소유 게스트
  create_request_id UUID NOT NULL,                     -- 프론트가 발급하는 생성 요청 키. 같은 시도의 재요청에 재사용
  title TEXT NOT NULL,                                 -- 할 일 제목. 같은 날짜에도 중복 허용
  planned_date DATE NOT NULL,                          -- 할 일을 배치할 계획 날짜. 실제 완료일과 별개
  sort_order INTEGER NOT NULL,                         -- 해당 날짜 목록에서 사용자가 정한 순번
  reference_start_time TIME,                           -- 참고용 시작 시각. 미입력 시 NULL
  reference_end_time TIME,                             -- 참고용 종료 시각. 미입력 시 NULL
  completed_at TIMESTAMPTZ,                            -- 실제 완료 시각. 미완료 또는 완료 취소 시 NULL
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP, -- 게스트 생성 시각
  last_modified_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP, -- 게스트 최근 정보 변경 시각
  version INTEGER NOT NULL DEFAULT 0,                  -- 낙관적 락으로 동시 수정 충돌을 감지하는 버전
  UNIQUE (guest_id, create_request_id)                  -- 같은 게스트의 동일 생성 시도를 한 행으로 제한
);