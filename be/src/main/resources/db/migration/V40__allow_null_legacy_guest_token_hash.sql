-- 신규 가입은 세션 테이블에만 해시를 저장한다. 기존 게스트의 해시와 UNIQUE 제약은 유지한다.
ALTER TABLE guest ALTER COLUMN auth_token_hash DROP NOT NULL;
