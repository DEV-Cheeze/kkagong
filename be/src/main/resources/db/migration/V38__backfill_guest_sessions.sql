-- 기존 쿠키를 계속 사용할 수 있도록 이관 시각에 유효한 토큰 해시와 만료 시각을 복사한다.
INSERT INTO guest_session (guest_id, token_hash, expires_at)
SELECT guest_id, auth_token_hash, expires_at
FROM guest
WHERE expires_at > CURRENT_TIMESTAMP;
