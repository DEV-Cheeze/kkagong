package kkagong.be.domain.inquiry.service;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

final class InquiryAttachmentValidator {

  private static final int MAX_ATTACHMENTS = 3;
  private static final long MAX_FILE_SIZE = 5L * 1024 * 1024;

  private InquiryAttachmentValidator() {
  }

  static List<ValidatedAttachment> validate(List<MultipartFile> files) {
    if (files == null) {
      return List.of();
    }

    // 브라우저가 파일을 선택하지 않은 입력도 빈 파트로 보내는 경우는 생략으로 처리한다.
    List<MultipartFile> selectedFiles = files.stream()
        .filter(file -> !file.isEmpty() || StringUtils.hasText(file.getOriginalFilename()))
        .toList();
    if (selectedFiles.size() > MAX_ATTACHMENTS) {
      throw new ErrorException(ErrorCode.INVALID_INQUIRY_ATTACHMENT);
    }

    // 최대 3개에 각각 5 MiB까지 허용하므로 파일 합계는 최대 15 MiB다.
    return selectedFiles.stream().map(InquiryAttachmentValidator::validateFile).toList();
  }

  private static ValidatedAttachment validateFile(MultipartFile file) {
    if (file.getSize() > MAX_FILE_SIZE) {
      throw new ErrorException(ErrorCode.UPLOAD_TOO_LARGE);
    }
    if (file.isEmpty()) {
      throw new ErrorException(ErrorCode.INVALID_INQUIRY_ATTACHMENT);
    }

    // 업로드 이름에서 경로를 걷어내고 확장자로 예상 이미지 형식을 정한다.
    String originalFilename = file.getOriginalFilename();
    String filename = originalFilename == null
        ? "" : StringUtils.getFilename(originalFilename.replace('\\', '/'));
    if (!StringUtils.hasText(filename) || filename.chars().anyMatch(Character::isISOControl)) {
      throw new ErrorException(ErrorCode.INVALID_INQUIRY_ATTACHMENT);
    }

    String extension = StringUtils.getFilenameExtension(filename);
    if (extension == null) {
      throw new ErrorException(ErrorCode.INVALID_INQUIRY_ATTACHMENT);
    }
    String format = switch (extension.toLowerCase(Locale.ROOT)) {
      case "png" -> "png";
      case "jpg", "jpeg" -> "jpeg";
      default -> throw new ErrorException(ErrorCode.INVALID_INQUIRY_ATTACHMENT);
    };

    // 클라이언트가 보낸 Content-Type 대신 실제 이미지 헤더에서 형식과 크기 정보를 읽는다.
    if (!matchesImageFormat(file, format)) {
      throw new ErrorException(ErrorCode.INVALID_INQUIRY_ATTACHMENT);
    }
    return new ValidatedAttachment(file, filename, "image/" + format);
  }

  private static boolean matchesImageFormat(MultipartFile file, String format) {
    try (var stream = file.getInputStream(); var image = new MemoryCacheImageInputStream(stream)) {
      var readers = ImageIO.getImageReaders(image);
      if (!readers.hasNext()) {
        return false;
      }

      ImageReader reader = readers.next();
      try {
        if (!format.equalsIgnoreCase(reader.getFormatName())) {
          return false;
        }
        reader.setInput(image, true, true);
        return reader.getWidth(0) > 0 && reader.getHeight(0) > 0;
      } finally {
        reader.dispose();
      }
    } catch (IOException | IllegalArgumentException exception) {
      throw new ErrorException(ErrorCode.INVALID_INQUIRY_ATTACHMENT, exception);
    }
  }

  record ValidatedAttachment(MultipartFile file, String originalFilename, String contentType) {
  }
}
