package kkagong.be.domain.inquiry.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

@Configuration(proxyBeanMethods = false)
public class InquiryS3Config {

  @Bean
  @Lazy
  public S3Client inquiryS3Client(@Value("${kkagong.inquiry.s3.region:}") String region) {
    // 첨부가 있을 때 클라이언트를 만들고, 자격 증명은 AWS SDK의 기본 공급 체인에서 읽는다.
    var builder = S3Client.builder();
    if (!region.isBlank()) {
      builder.region(Region.of(region.strip()));
    }
    return builder.build();
  }
}
