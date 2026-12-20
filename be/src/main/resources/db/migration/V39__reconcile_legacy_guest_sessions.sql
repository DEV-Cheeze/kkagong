-- 이중 저장 전후에 빠진 세션을 채우고, 기존 토큰의 최종 만료 시각을 반영한다.
INSERT INTO guest_session (guest_id, token_hash, expires_at)
SELECT g.guest_id, g.auth_token_hash, g.expires_at
FROM guest g
LEFT JOIN guest_session s ON s.token_hash = g.auth_token_hash
-- 유효한 기존 토큰 중 세션이 없거나, 같은 게스트의 유효한 세션 기한이 다른 경우만 고른다.
WHERE g.expires_at > CURRENT_TIMESTAMP
    AND (s.id IS NULL OR (
        s.guest_id = g.guest_id
        AND s.expires_at > CURRENT_TIMESTAMP
        AND s.revoked_at IS NULL
        AND s.expires_at <> g.expires_at
    ))
-- 재방문처럼 게스트 행을 먼저 잠가 오래된 기한이 동시 갱신을 덮어쓰지 않도록 한다.
ORDER BY g.guest_id
FOR NO KEY UPDATE OF g
ON CONFLICT (token_hash) DO UPDATE
SET expires_at = EXCLUDED.expires_at
-- 충돌한 행의 최신 상태를 다시 확인해 만료·폐기된 세션을 되살리지 않는다.
WHERE guest_session.guest_id = EXCLUDED.guest_id
    AND guest_session.expires_at > CURRENT_TIMESTAMP
    AND guest_session.revoked_at IS NULL
    AND guest_session.expires_at <> EXCLUDED.expires_at;
