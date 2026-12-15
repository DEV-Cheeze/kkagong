-- STOMP 핸드셰이크에서 주소별 최신 차단 ID를 조회한다.
CREATE INDEX idx_ip_block_address_id ON ip_block (ip_address, id DESC);
