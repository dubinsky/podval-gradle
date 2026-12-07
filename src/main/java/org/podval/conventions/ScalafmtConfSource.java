package org.podval.conventions;

import org.gradle.api.GradleException;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads {@code .scalafmt.conf} from a local checkout, or downloads it.
 * A {@link ValueSource} so the configuration cache stores the bytes.
 */
public abstract class ScalafmtConfSource implements ValueSource<String, ScalafmtConfSource.Params> {
  public interface Params extends ValueSourceParameters {
    /** Absolute path of the checkout file, or empty when the build should download. */
    Property<String> getLocalPath();

    Property<String> getUrl();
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
    return download(getParameters().getUrl().get());
  }

  private static String download(String url) {
    HttpURLConnection connection = null;
    try {
      connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
      connection.setInstanceFollowRedirects(true);
      connection.setConnectTimeout(30_000);
      connection.setReadTimeout(30_000);
      connection.setRequestProperty("Accept", "text/plain");
      connection.setRequestProperty("User-Agent", "podval-gradle");
      int status = connection.getResponseCode();
      if (status != HttpURLConnection.HTTP_OK) {
        throw new GradleException("Could not download " + url + ": HTTP " + status);
      }
      try (InputStream in = connection.getInputStream()) {
        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }
    } catch (GradleException e) {
      throw e;
    } catch (IOException e) {
      throw new GradleException("Could not download " + url, e);
    } finally {
      if (connection != null) {
        connection.disconnect();
      }
    }
  }
}
