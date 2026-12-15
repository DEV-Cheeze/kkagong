package kkagong.be.domain.inquiry.controller;

import java.nio.charset.StandardCharsets;
import kkagong.be.domain.inquiry.entity.InquiryAttachment;
import kkagong.be.domain.inquiry.service.S3InquiryAttachmentStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class InquiryAttachmentDownloadResponse {

  private final S3InquiryAttachmentStorage attachmentStorage;

  public ResponseEntity<InputStreamResource> create(InquiryAttachment attachment, String method) {
    // 저장할 때 확인한 형식과 크기, UTF-8 원본 파일명을 다운로드 헤더에 담는다.
    var disposition = ContentDisposition.attachment()
        .filename(attachment.getOriginalFilename(), StandardCharsets.UTF_8)
        .build();
    var response = ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .contentType(MediaType.parseMediaType(attachment.getContentType()))
        .contentLength(attachment.getSizeBytes())
        .cacheControl(CacheControl.noStore());

    // 권한을 확인한 HEAD 요청에는 S3 파일을 열지 않고 헤더만 반환한다.
    if (HttpMethod.HEAD.matches(method)) {
      return response.build();
    }

    // 권한 조회 트랜잭션이 끝난 뒤 비공개 S3 스트림을 열고, MVC가 응답을 전송하며 스트림을 닫는다.
    return response.body(new InputStreamResource(attachmentStorage.openDownload(attachment.getObjectKey())));
  }
}
