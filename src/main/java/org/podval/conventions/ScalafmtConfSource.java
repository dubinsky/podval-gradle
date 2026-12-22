package org.podval.conventions;

import org.gradle.api.GradleException;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads {@code .scalafmt.conf} from a local checkout, or from the plugin classpath.
 * A {@link ValueSource} so the configuration cache stores the bytes.
 */
public abstract class ScalafmtConfSource implements ValueSource<String, ScalafmtConfSource.Params> {
  public interface Params extends ValueSourceParameters {
    /** Absolute path of the checkout file, or empty when the build should use the plugin resource. */
    Property<String> getLocalPath();
  }

  @Override
  public String obtain() {
    String local = getParameters().getLocalPath().get();
    if (!local.isEmpty()) {
      try {
        return Files.readString(Path.of(local));
      } catch (IOException e) {
        throw new GradleException("Could not read " + local, e);
      }
    }
    return packaged();
  }

  static String packaged() {
    try (InputStream in = ScalafmtConfSource.class.getResourceAsStream("/" + ScalafmtConf.CONF_NAME)) {
      if (in == null) {
        throw new GradleException("Plugin is missing packaged " + ScalafmtConf.CONF_NAME);
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new GradleException("Could not read packaged " + ScalafmtConf.CONF_NAME, e);
    }
  }
}
