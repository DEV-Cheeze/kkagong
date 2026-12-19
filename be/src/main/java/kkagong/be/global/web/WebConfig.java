package kkagong.be.global.web;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

  @Override
  public void addCorsMappings(CorsRegistry registry) {
    registry.addMapping("/**") //cors 허용 api 경로
        .allowedOrigins("https://kkagong.kro.kr", "http://localhost:3000") //프론트 주소 허용
        .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS") //api 요청 방식 허용
        .allowedHeaders("Authorization", "x-refresh-token", "Content-Type", "X-CSRF-TOKEN") //요청 헤더 허용
        .exposedHeaders("Authorization")
        .allowCredentials(true) //인증된 쿠키 허용
        .maxAge(3600); //프라플라이트 요청 캐싱 제한 시간
  }
}
