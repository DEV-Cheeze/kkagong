package kkagong.be.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

public final class TestJvmClasspath {

  private TestJvmClasspath() {
  }

  public static Path writeJar(Path output, Class<?> testClass) throws IOException {
    // Gradle 테스트 클래스패스를 JAR에 기록해 Windows 명령행 길이 제한을 피한다.
    Set<String> classpath = new LinkedHashSet<>();
    for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
      if (!entry.isBlank()) {
        classpath.add(Path.of(entry).toUri().toASCIIString());
      }
    }
    for (ClassLoader loader = testClass.getClassLoader(); loader != null; loader = loader.getParent()) {
      if (loader instanceof URLClassLoader urls) {
        for (URL url : urls.getURLs()) {
          classpath.add(url.toExternalForm());
        }
      }
    }
    assertThat(classpath).isNotEmpty();
    var manifest = new Manifest();
    manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, String.join(" ", classpath));
    try (var out = new JarOutputStream(Files.newOutputStream(output), manifest)) {
      out.finish();
    }
    return output;
  }
}
