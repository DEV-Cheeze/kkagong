package kkagong.be.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {

  //4xx Error
  INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 형식이나 입력값이 올바르지 않습니다."),
  INVALID_INQUIRY_ATTACHMENT(HttpStatus.BAD_REQUEST, "첨부 파일의 형식과 개수를 확인해 주세요."),
  UPLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "첨부 파일의 허용 용량을 초과했습니다."),
  NICKNAME_TOO_LONG(HttpStatus.BAD_REQUEST, "닉네임은 12글자 이하여야합니다."),
  UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "인가되지 않은 접근입니다."),
  FORBIDDEN(HttpStatus.FORBIDDEN, "접근 권한이 없습니다."),
  IP_BLOCKED(HttpStatus.FORBIDDEN, "운영 정책에 따라 이 IP의 서비스 이용이 제한되었습니다."),
  EXPIRED_TOKEN(HttpStatus.UNAUTHORIZED, "유효하지 않은 인증 정보입니다."),
  INVALID_GOOGLE_LINK_REQUEST(HttpStatus.BAD_REQUEST, "구글 계정 연동을 처음부터 다시 시작해 주세요."),
  INVALID_GOOGLE_LOGIN_REQUEST(HttpStatus.BAD_REQUEST, "구글 로그인을 처음부터 다시 시작해 주세요."),
  INVALID_GOOGLE_SIGNUP_REQUEST(HttpStatus.BAD_REQUEST, "구글 로그인을 다시 진행한 뒤 가입해 주세요."),
  GOOGLE_LINK_REQUIRED(HttpStatus.CONFLICT, "기존 게스트에 구글 계정을 연동해 주세요."),
  GOOGLE_ACCOUNT_LINK_CONFLICT(HttpStatus.CONFLICT, "구글 계정 연동이 기존 연결과 충돌합니다."),
  INVALID_KAKAO_LINK_REQUEST(HttpStatus.BAD_REQUEST, "카카오 계정 연동을 처음부터 다시 시작해 주세요."),
  INVALID_KAKAO_LOGIN_REQUEST(HttpStatus.BAD_REQUEST, "카카오 로그인을 처음부터 다시 시작해 주세요."),
  INVALID_KAKAO_SIGNUP_REQUEST(HttpStatus.BAD_REQUEST, "카카오 로그인을 다시 진행한 뒤 가입해 주세요."),
  KAKAO_LINK_REQUIRED(HttpStatus.CONFLICT, "기존 게스트에 카카오 계정을 연동해 주세요."),
  KAKAO_ACCOUNT_LINK_CONFLICT(HttpStatus.CONFLICT, "카카오 계정 연동이 기존 연결과 충돌합니다."),
  GUEST_OAUTH_PROVIDER_UNAVAILABLE(HttpStatus.NOT_FOUND, "사용할 수 없는 소셜 인증 제공자입니다."),

  //5xx Error
  INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요."),

  //Business Error
  NOTICE_NOT_FOUND(HttpStatus.NOT_FOUND, "공지를 찾을 수 없습니다."),
  NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "알림을 찾을 수 없습니다."),
  INQUIRY_NOT_FOUND(HttpStatus.NOT_FOUND, "문의를 찾을 수 없습니다."),
  INQUIRY_ATTACHMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "첨부 파일을 찾을 수 없습니다."),
  INQUIRY_ASSIGNMENT_CONFLICT(HttpStatus.CONFLICT, "현재 상태에서는 문의를 본인에게 배정할 수 없습니다."),
  INQUIRY_REASSIGNMENT_CONFLICT(HttpStatus.CONFLICT, "처리 중인 문의만 재배정할 수 있습니다."),
  INQUIRY_ASSIGNEE_NOT_FOUND(HttpStatus.NOT_FOUND, "배정할 수 있는 운영자를 찾을 수 없습니다."),
  INQUIRY_EDIT_CONFLICT(HttpStatus.CONFLICT, "처리 중인 문의의 답변 초안과 내부 메모만 저장할 수 있습니다."),
  INQUIRY_ANSWER_CONFIRMATION_CONFLICT(HttpStatus.CONFLICT, "처리 중인 문의만 답변을 확정할 수 있습니다."),
  INQUIRY_ANSWER_DRAFT_REQUIRED(HttpStatus.CONFLICT, "답변 초안을 저장한 뒤 확정해 주세요."),
  REPORT_NOT_FOUND(HttpStatus.NOT_FOUND, "신고를 찾을 수 없습니다."),
  REPORT_ASSIGNMENT_CONFLICT(HttpStatus.CONFLICT, "현재 상태에서는 신고를 본인에게 배정할 수 없습니다."),
  REPORT_REVIEW_CONFLICT(HttpStatus.CONFLICT, "검토 중인 신고의 검토 내용만 수정할 수 있습니다."),
  REPORT_RESOLUTION_CONFLICT(HttpStatus.CONFLICT, "현재 상태에서는 신고를 해당 결과로 확정할 수 없습니다."),
  REPORT_RESOLUTION_ACTION_REQUIRED(HttpStatus.CONFLICT, "확정된 조치를 신고에 연결한 경우에만 조치 적용으로 처리할 수 있습니다."),
  CASE_EVIDENCE_RETENTION_PROPOSAL_EXISTS(HttpStatus.CONFLICT, "이미 보관 제안이 등록된 자료입니다."),
  CASE_EVIDENCE_RETENTION_NOT_FOUND(HttpStatus.NOT_FOUND, "보관 제안을 찾을 수 없습니다."),
  CASE_EVIDENCE_RETENTION_ALREADY_DECIDED(HttpStatus.CONFLICT, "이미 승인 또는 반려된 보관 제안입니다."),
  ADMIN_TARGET_GUEST_NOT_FOUND(HttpStatus.NOT_FOUND, "대상 게스트를 찾을 수 없습니다."),
  GUEST_SANCTION_NO_ROOM_PARTICIPATION(HttpStatus.CONFLICT, "공동 카페에 참여 중인 게스트만 강제 퇴장할 수 있습니다."),
  GUEST_SANCTION_NOT_FOUND(HttpStatus.NOT_FOUND, "해제할 제재를 찾을 수 없습니다."),
  GUEST_SANCTION_NOT_ACTIVE(HttpStatus.CONFLICT, "현재 유효한 이용 제한만 해제할 수 있습니다."),
  ADMIN_GUEST_ACCESS_IP_NOT_FOUND(HttpStatus.NOT_FOUND, "열람할 수 있는 접속 IP가 없습니다."),
  ADMIN_IP_BLOCK_NOT_FOUND(HttpStatus.NOT_FOUND, "대상 IP 차단 규칙을 찾을 수 없습니다."),
  ADMIN_IP_BLOCK_ALREADY_ACTIVE(HttpStatus.CONFLICT, "이미 차단 중인 IP입니다."),
  ADMIN_IP_BLOCK_NOT_ACTIVE(HttpStatus.CONFLICT, "현재 적용 중인 IP 차단만 해제할 수 있습니다."),
  INVALID_IP_BLOCK_DURATION(HttpStatus.BAD_REQUEST, "차단 기간은 저장 가능한 만료 시각을 갖는 양의 정수 분으로 입력해 주세요."),
  INVALID_GUEST_RETENTION_EXTENSION(HttpStatus.BAD_REQUEST, "새 만료 시각은 기존 보관 기한보다 늦어야 합니다."),
  MANAGER_INVITATION_UNAVAILABLE(HttpStatus.CONFLICT, "현재 상태에서는 매니저 초대를 발급할 수 없습니다."),
  MANAGER_INVITATION_INVALID(HttpStatus.FORBIDDEN, "사용할 수 없는 매니저 초대입니다."),
  OPERATOR_LOGIN_ID_IN_USE(HttpStatus.CONFLICT, "이미 사용 중인 운영자 로그인 ID입니다."),
  GUEST_NOT_FOUND(HttpStatus.BAD_REQUEST, "사용자를 찾을 수 없습니다."),
  GUEST_ALREADY_EXISTS(HttpStatus.BAD_REQUEST, "이미 존재하는 사용자입니다."),
  SOUND_VOLUME_OUT_OF_RANGE(HttpStatus.BAD_REQUEST, "음량은 0부터 100까지 입력할 수 있습니다."),
  INVALID_TIMER_SETTINGS(HttpStatus.BAD_REQUEST, "타이머 시간은 1분 ≤ 일반 휴식 ≤ 긴 휴식 ≤ 집중 ≤ 180분이어야 합니다."),
  TIMER_INTERVAL_MISMATCH(HttpStatus.CONFLICT, "현재 타이머 구간과 일치하지 않습니다."),
  INVALID_TIMER_STATE(HttpStatus.CONFLICT, "현재 타이머 상태에서 실행할 수 없는 조작입니다."),
  ROOM_CAPACITY_REACHED(HttpStatus.CONFLICT, "공동 좌석이 가득 찼습니다. 개인 모드로 계속하거나 잠시 후 다시 시도해 주세요."),
  ROOM_ACCESS_DENIED(HttpStatus.FORBIDDEN, "현재 참여 중인 방만 조회할 수 있습니다."),
  ROOM_PARTICIPATION_CHANGED(HttpStatus.CONFLICT, "현재 방 참여 정보가 변경되었습니다."),
  ROOM_STATE_CHANGED(HttpStatus.CONFLICT, "테이블 배치가 바뀌었어요. 최신 상태를 확인해 주세요."),
  CHEER_NOTE_COOLDOWN(HttpStatus.TOO_MANY_REQUESTS, "응원 쪽지는 30초에 한 번 보낼 수 있어요."),
  ROOM_SEAT_OCCUPIED(HttpStatus.CONFLICT, "이미 사용 중인 좌석입니다."),
  SHARED_ROOM_RESTRICTED(HttpStatus.FORBIDDEN, "공동 카페 이용이 제한되었습니다."),
  FULL_SERVICE_RESTRICTED(HttpStatus.FORBIDDEN, "운영 정책에 따라 서비스 이용이 제한되었습니다."),
  TODO_LOCK_TIMEOUT(HttpStatus.CONFLICT, "다른 할 일 변경을 처리 중입니다. 잠시 후 다시 시도해 주세요."),
  TODO_DAILY_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "하루에 미완료 할 일을 최대 30개까지 등록할 수 있습니다."),
  TODO_DETAILS_CONFLICT(HttpStatus.CONFLICT, "다른 탭에서 할 일을 먼저 수정했습니다. 최신 내용을 확인한 뒤 다시 저장해 주세요."),
  TODO_MOVE_CONFLICT(HttpStatus.CONFLICT, "다른 탭에서 할 일을 먼저 변경했습니다. 최신 내용을 확인한 뒤 다시 이동해 주세요."),
  TODO_COMPLETION_CONFLICT(HttpStatus.CONFLICT, "다른 요청에서 할 일을 먼저 변경했습니다. 최신 내용을 확인한 뒤 다시 시도해 주세요."),
  TODO_DELETE_CONFLICT(HttpStatus.CONFLICT, "다른 요청에서 할 일을 먼저 변경했습니다. 최신 내용을 확인한 뒤 다시 삭제해 주세요."),
  TODO_COMPLETED_MOVE_NOT_ALLOWED(HttpStatus.CONFLICT, "완료한 할 일의 계획 날짜는 변경할 수 없습니다."),
  TODO_COMPLETED_SELECT_NOT_ALLOWED(HttpStatus.CONFLICT, "완료한 할 일은 현재 할 일로 선택할 수 없습니다."),
  TODO_NOT_FOUND(HttpStatus.NOT_FOUND, "할 일을 찾을 수 없습니다."),
  TODO_ORDER_LIST_MISMATCH(HttpStatus.CONFLICT, "정렬할 할 일 목록이 현재 목록과 일치하지 않습니다. 최신 목록을 확인한 뒤 다시 시도해 주세요."),
  TODO_ORDER_CONFLICT(HttpStatus.CONFLICT, "다른 요청에서 할 일을 먼저 변경했습니다. 최신 목록을 확인한 뒤 순서를 다시 변경해 주세요.")
  ;
  private final HttpStatus httpStatus;
  private final String message;
}
