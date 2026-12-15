package kkagong.be.global.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.util.matcher.InetAddressMatcher;
import org.springframework.security.util.matcher.InetAddressMatchers;
import org.springframework.stereotype.Component;

@Component
public class ClientIpResolver {

  private static final String FORWARDED_FOR = "X-Forwarded-For";
  private static final String IPV4_OCTET = "(?:25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])";
  private static final Pattern IPV4_LITERAL = Pattern.compile(IPV4_OCTET + "(?:\\." + IPV4_OCTET + "){3}");
  private static final Pattern IPV6_LITERAL = Pattern.compile("[0-9A-Fa-f:.]+");
  private static final Pattern PREFIX_LENGTH = Pattern.compile("[0-9]{1,3}");

  private final List<InetAddressMatcher> trustedProxies;

  public ClientIpResolver(@Value("${kkagong.network.trusted-proxies:}") String trustedProxies) {
    // 배포 설정의 주소와 CIDR을 시작 시점에 파싱해 요청마다 다시 계산하지 않는다.
    this.trustedProxies = Arrays.stream(trustedProxies.split(","))
        .map(String::strip)
        .filter(proxy -> !proxy.isEmpty())
        .map(ClientIpResolver::createProxyMatcher)
        .toList();
  }

  public Optional<String> resolve(HttpServletRequest request) {
    var headers = request.getHeaders(FORWARDED_FOR);
    return resolve(request.getRemoteAddr(), headers == null ? List.of() : Collections.list(headers));
  }

  public static Optional<String> normalizeAddress(String address) {
    return Optional.ofNullable(parseLiteral(address)).map(InetAddress::getHostAddress);
  }

  // HTTP 요청과 STOMP 핸드셰이크의 원격 주소 및 헤더 값에 같은 판정 규칙을 적용한다.
  public Optional<String> resolve(String remoteAddress, List<String> forwardedForHeaders) {
    InetAddress peer = parseLiteral(remoteAddress);
    if (peer == null) {
      return Optional.empty();
    }
    if (!isTrustedProxy(peer)) {
      return Optional.of(peer.getHostAddress());
    }
    if (forwardedForHeaders == null || forwardedForHeaders.isEmpty()) {
      return Optional.empty();
    }

    // 여러 헤더의 순서를 유지하고, 오른쪽부터 신뢰하는 프록시 주소를 건너뛴다.
    String[] addresses = String.join(",", forwardedForHeaders).split(",", -1);
    for (int index = addresses.length - 1; index >= 0; index--) {
      InetAddress address = parseLiteral(addresses[index]);
      if (address == null) {
        // 판정할 수 없는 항목 왼쪽에는 검증되지 않은 값이 올 수 있다.
        return Optional.empty();
      }
      if (!isTrustedProxy(address)) {
        return Optional.of(address.getHostAddress());
      }
    }
    return Optional.empty();
  }

  private boolean isTrustedProxy(InetAddress address) {
    return trustedProxies.stream().anyMatch(proxy -> proxy.matches(address));
  }

  private static InetAddressMatcher createProxyMatcher(String proxy) {
    String[] parts = proxy.split("/", 2);
    InetAddress address = parseLiteral(parts[0]);
    String prefix = parts.length == 2 ? parts[1] : null;
    if (address == null || (prefix != null && !PREFIX_LENGTH.matcher(prefix).matches())) {
      throw new IllegalArgumentException("허용 프록시는 IPv4·IPv6 주소 또는 CIDR로 지정해야 합니다.");
    }

    String addressPattern = address.getHostAddress() + (prefix == null ? "" : "/" + prefix);
    InetAddressMatcher matcher = InetAddressMatchers.fromIpAddress(addressPattern);
    // CIDR 비교는 같은 주소 계열에서만 수행한다.
    return candidate -> candidate != null && candidate.getClass() == address.getClass()
        && matcher.matches(candidate);
  }

  private static InetAddress parseLiteral(String value) {
    if (value == null) {
      return null;
    }
    String address = value.strip();
    try {
      // 유효한 IPv4 형식과 대괄호로 감싼 IPv6만 JDK 리터럴 파싱으로 처리한다.
      if (IPV4_LITERAL.matcher(address).matches()) {
        return InetAddress.getByName(address);
      }
      if (address.indexOf(':') >= 0 && IPV6_LITERAL.matcher(address).matches()) {
        return InetAddress.getByName("[" + address + "]");
      }
    } catch (UnknownHostException invalidLiteral) {
      return null;
    }
    return null;
  }
}
