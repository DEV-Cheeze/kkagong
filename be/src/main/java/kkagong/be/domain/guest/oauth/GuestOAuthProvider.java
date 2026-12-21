package kkagong.be.domain.guest.oauth;

import java.util.Locale;
import kkagong.be.global.exception.ErrorCode;

enum GuestOAuthProvider {
  GOOGLE(ErrorCode.INVALID_GOOGLE_LINK_REQUEST, ErrorCode.INVALID_GOOGLE_LOGIN_REQUEST,
      ErrorCode.INVALID_GOOGLE_SIGNUP_REQUEST, ErrorCode.GOOGLE_LINK_REQUIRED, ErrorCode.GOOGLE_ACCOUNT_LINK_CONFLICT),
  KAKAO(ErrorCode.INVALID_KAKAO_LINK_REQUEST, ErrorCode.INVALID_KAKAO_LOGIN_REQUEST,
      ErrorCode.INVALID_KAKAO_SIGNUP_REQUEST, ErrorCode.KAKAO_LINK_REQUIRED, ErrorCode.KAKAO_ACCOUNT_LINK_CONFLICT);

  static final String PATH_VARIABLE = "{provider:google|kakao}";

  final ErrorCode invalidLink;
  final ErrorCode invalidLogin;
  final ErrorCode invalidSignup;
  final ErrorCode linkRequired;
  final ErrorCode linkConflict;

  GuestOAuthProvider(ErrorCode invalidLink, ErrorCode invalidLogin, ErrorCode invalidSignup,
      ErrorCode linkRequired, ErrorCode linkConflict) {
    this.invalidLink = invalidLink;
    this.invalidLogin = invalidLogin;
    this.invalidSignup = invalidSignup;
    this.linkRequired = linkRequired;
    this.linkConflict = linkConflict;
  }

  static GuestOAuthProvider fromPath(String value) {
    return valueOf(value.toUpperCase(Locale.ROOT));
  }

  String path() {
    return name().toLowerCase(Locale.ROOT);
  }
}
