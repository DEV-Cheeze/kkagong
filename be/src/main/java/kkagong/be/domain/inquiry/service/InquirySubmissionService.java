package kkagong.be.domain.inquiry.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.inquiry.dto.response.InquiryCreateResponse;
import kkagong.be.domain.inquiry.entity.Inquiry;
import kkagong.be.domain.inquiry.entity.InquiryAttachment;
import kkagong.be.domain.inquiry.service.InquiryAttachmentValidator.ValidatedAttachment;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@Service
@RequiredArgsConstructor
public class InquirySubmissionService {

  private final GuestRepository guestRepository;
  private final S3InquiryAttachmentStorage attachmentStorage;
  private final InquiryWriter inquiryWriter;

  public InquiryCreateResponse submit(Long guestId, String title, String body,
      List<MultipartFile> files) {
    // 제목·본문과 모든 첨부를 검증한 뒤 업로드를 시작한다.
    var guest = guestRepository.findById(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));
    Inquiry inquiry = Inquiry.builder().guest(guest).title(title).body(body).build();
    List<ValidatedAttachment> validatedAttachments = InquiryAttachmentValidator.validate(files);

    Map<String, String> uploadedVersions = new LinkedHashMap<>();
    try {
      // S3 업로드를 마치고 DB 트랜잭션이 커밋되면 접수 결과를 돌려준다.
      List<InquiryAttachment> attachments = uploadAttachments(inquiry, validatedAttachments, uploadedVersions);
      return inquiryWriter.save(inquiry, attachments);
    } catch (RuntimeException exception) {
      // 업로드나 DB 저장에 실패하면 이 요청에서 사용한 객체들을 정리한다.
      cleanUpUploads(uploadedVersions);
      throw exception;
    }
  }

  private List<InquiryAttachment> uploadAttachments(Inquiry inquiry, List<ValidatedAttachment> files,
      Map<String, String> uploadedVersions) {
    List<InquiryAttachment> attachments = new ArrayList<>(files.size());
    for (ValidatedAttachment attachment : files) {
      String objectKey = "inquiries/" + UUID.randomUUID();
      // PUT 응답을 받기 전에 연결이 끊겨도 객체를 정리할 수 있도록 키를 먼저 기록한다.
      uploadedVersions.put(objectKey, null);
      String versionId = attachmentStorage.upload(objectKey, attachment.file(), attachment.contentType());
      uploadedVersions.put(objectKey, versionId);

      attachments.add(InquiryAttachment.builder()
          .inquiry(inquiry)
          .objectKey(objectKey)
          .originalFilename(attachment.originalFilename())
          .contentType(attachment.contentType())
          .sizeBytes(attachment.file().getSize())
          .attachmentOrder(attachments.size() + 1)
          .build());
    }
    return attachments;
  }

  private void cleanUpUploads(Map<String, String> uploadedVersions) {
    uploadedVersions.forEach((objectKey, versionId) -> {
      try {
        attachmentStorage.delete(objectKey, versionId);
      } catch (RuntimeException exception) {
        // 한 객체의 삭제가 실패해도 나머지 객체를 정리하고 원래 요청 실패를 유지한다.
        log.warn("문의 첨부 정리 실패. objectKey={}", objectKey, exception);
      }
    });
  }
}
