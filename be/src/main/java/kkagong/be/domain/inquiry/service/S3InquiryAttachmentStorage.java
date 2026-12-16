package kkagong.be.domain.inquiry.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.ContentStreamProvider;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

@Component
public class S3InquiryAttachmentStorage {

  private static final Duration PURGE_CALL_TIMEOUT = Duration.ofSeconds(15);

  private final ObjectProvider<S3Client> s3Clients;
  private final String bucket;

  public S3InquiryAttachmentStorage(@Qualifier("inquiryS3Client") ObjectProvider<S3Client> s3Clients,
      @Value("${kkagong.inquiry.s3.bucket:}") String bucket) {
    this.s3Clients = s3Clients;
    this.bucket = bucket.strip();
  }

  public String upload(String objectKey, MultipartFile file, String contentType) {
    // 재전송할 때도 동일한 파일을 읽을 수 있도록 SDK에 스트림을 여는 함수를 전달한다.
    var streams = ContentStreamProvider.fromInputStreamSupplier(() -> openStream(file));
    var body = RequestBody.fromContentProvider(streams, file.getSize(), contentType);
    var request = PutObjectRequest.builder()
        .bucket(requiredBucket())
        .key(objectKey)
        .contentType(contentType)
        .build();

    // 비공개 버킷에는 검증된 형식과 서버가 생성한 객체 키로 업로드한다.
    return s3Clients.getObject().putObject(request, body).versionId();
  }

  public InputStream openDownload(String objectKey) {
    // 업로드에 사용하는 비공개 버킷에서 객체 본문을 스트림으로 받는다.
    var request = GetObjectRequest.builder()
        .bucket(requiredBucket())
        .key(objectKey)
        .build();
    try {
      return s3Clients.getObject().getObject(request);
    } catch (NoSuchKeyException exception) {
      // S3에서 객체를 찾을 수 없는 경우에도 첨부 조회의 공통 404를 사용한다.
      throw new ErrorException(ErrorCode.INQUIRY_ATTACHMENT_NOT_FOUND, exception);
    }
  }

  public void delete(String objectKey, String versionId) {
    // 버전 관리 버킷에서도 업로드 응답으로 확인한 버전을 직접 제거한다.
    var request = DeleteObjectRequest.builder()
        .bucket(requiredBucket())
        .key(objectKey)
        .versionId(versionId)
        .build();
    s3Clients.getObject().deleteObject(request);
  }

  public void purge(String objectKey) {
    var client = s3Clients.getObject();
    String bucketName = requiredBucket();
    var request = ListObjectVersionsRequest.builder().bucket(bucketName).prefix(objectKey)
        .overrideConfiguration(options -> options.apiCallTimeout(PURGE_CALL_TIMEOUT)).build();
    var versions = new ArrayList<String>();
    var deleteMarkers = new ArrayList<String>();

    // 목록을 끝까지 읽은 뒤 정확히 같은 키의 버전만 제거한다. 접두사가 같은 다른 객체는 건드리지 않는다.
    for (var page : client.listObjectVersionsPaginator(request)) {
      page.versions().stream().filter(version -> objectKey.equals(version.key()))
          .forEach(version -> versions.add(version.versionId()));
      page.deleteMarkers().stream().filter(marker -> objectKey.equals(marker.key()))
          .forEach(marker -> deleteMarkers.add(marker.versionId()));
    }

    // 데이터 버전을 먼저 지워 삭제 마커를 없앴을 때 이전 버전이 다시 노출되는 일을 막는다.
    versions.addAll(deleteMarkers);
    for (String versionId : versions) {
      client.deleteObject(DeleteObjectRequest.builder().bucket(bucketName).key(objectKey).versionId(versionId)
          .overrideConfiguration(options -> options.apiCallTimeout(PURGE_CALL_TIMEOUT)).build());
    }
  }

  private String requiredBucket() {
    if (bucket.isBlank()) {
      throw new IllegalStateException("문의 첨부 저장용 S3 버킷이 설정되지 않았습니다.");
    }
    return bucket;
  }

  private static InputStream openStream(MultipartFile file) {
    try {
      return file.getInputStream();
    } catch (IOException exception) {
      throw new UncheckedIOException(exception);
    }
  }
}
