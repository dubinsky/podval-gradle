package org.podval.conventions;

import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.component.SoftwareComponent;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DuplicatesStrategy;
import org.gradle.api.internal.file.copy.CopySpecInternal;
import org.gradle.api.internal.file.copy.DefaultCopySpec;
import org.gradle.api.plugins.BasePluginExtension;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.publish.PublishingExtension;
import org.gradle.api.publish.maven.MavenPublication;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.bundling.Jar;
import org.gradle.plugin.devel.GradlePluginDevelopmentExtension;
import org.gradle.plugins.signing.SigningExtension;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Publishing: sources jar, jar duplicates/manifest, Maven publication POM, in-memory signing.
 * When {@code scala} is already applied, registers the ScalaDoc {@code javadocJar} immediately so a
 * later {@code withJavadocJar()} keeps that task. In {@code afterEvaluate}: ScalaDoc
 * {@code javadocJar} before {@code withJavadocJar()}, then a {@code library} publication when
 * {@code java} is present and {@code java-gradle-plugin} is not.
 * Applying {@code java-gradle-plugin} from a later {@code afterEvaluate} after that publication
 * was created fails.
 * Applies {@code maven-publish} and {@code signing}. Does not apply {@code java} or {@code scala}.
 */
public final class ConventionsPublishPlugin implements Plugin<Project> {
  public static final String PLUGIN_ID = "org.podval.conventions.publish";
  public static final String EXTENSION_NAME = "podvalPublish";
  public static final String LIBRARY_PUBLICATION = "library";
  public static final String JAVA_GRADLE_PLUGIN_ID = "java-gradle-plugin";

  private boolean createdLibrary;

  @Override
  public void apply(Project project) {
    PublishExtension extension = project.getExtensions().create(EXTENSION_NAME, PublishExtension.class);
    // Realized when the POM or the jar manifest is written, after base.archivesName is set.
    // The default archivesName is the project name.
    extension.getName().convention(project.provider(() -> {
      BasePluginExtension base = project.getExtensions().findByType(BasePluginExtension.class);
      if (base == null) {
        return project.getName();
      }
      return base.getArchivesName().get();
    }));
    // gradleProperty stays changing, so configuration cache probes the orElse fallback
    // even when the property is present. Return it again instead of throwing.
    Provider<String> gitHubRepositoryProperty = project.getProviders().gradleProperty("gitHubRepository");
    extension.getGitHubRepository().convention(
      gitHubRepositoryProperty.orElse(
        project.getProviders().provider(() -> {
          String value = gitHubRepositoryProperty.getOrNull();
          if (value != null) {
            return value;
          }
          throw new GradleException(
            "podvalPublish.gitHubRepository is required (e.g. 'dubinsky/xml')"
          );
        })
      )
    );
    Provider<GitHubRepository> gitHubRepository = extension.getGitHubRepository().map(GitHubRepository::parse);

    project.getPluginManager().withPlugin("java", unused -> configureJava(project, extension));
    project.getPluginManager().withPlugin("maven-publish", unused -> configurePublishing(project, extension, gitHubRepository));
    project.getPluginManager().withPlugin("signing", unused -> configureSigning(project));

    project.getPluginManager().apply("maven-publish");
    project.getPluginManager().apply("signing");

    project.getPluginManager().withPlugin(JAVA_GRADLE_PLUGIN_ID, unused -> {
      configureGradlePluginMetadata(project, gitHubRepository);
      rejectLateGradlePlugin(project);
    });

    // Register before com.gradle.plugin-publish can call withJavadocJar() during its apply.
    project.getPluginManager().withPlugin("scala", unused -> registerJavadocJarIfAbsent(project));

    project.afterEvaluate(ignored -> {
      if (project.getPluginManager().hasPlugin("scala")) {
        registerJavadocJarFromScalaDoc(project);
      }
      if (project.getPluginManager().hasPlugin("java")) {
        project.getExtensions().getByType(JavaPluginExtension.class).withJavadocJar();
      }
      if (project.getPluginManager().hasPlugin("java")) {
        maybeCreateLibraryPublication(project);
      }
    });
  }

  private static void registerJavadocJarIfAbsent(Project project) {
    if (!project.getTasks().getNames().contains("javadocJar")) {
      project.getTasks().register("javadocJar", Jar.class, jar -> configureScalaDocJar(project, jar));
    }
  }

  private static void registerJavadocJarFromScalaDoc(Project project) {
    if (!project.getTasks().getNames().contains("javadocJar")) {
      project.getTasks().register("javadocJar", Jar.class, jar -> configureScalaDocJar(project, jar));
      return;
    }
    // com.gradle.plugin-publish calls withJavadocJar() during its apply, so this task
    // already packages the javadoc task. CopySpec has no public setter for that source.
    Jar jar = project.getTasks().named("javadocJar", Jar.class).get();
    if (JavadocJarCopySpec.sourcesInclude(jar, "scaladoc")) {
      return;
    }
    if (!JavadocJarCopySpec.retargetJavadoc(jar, project.getTasks().named("scaladoc"))) {
      throw new GradleException(
        "Apply scala before org.podval.conventions.publish so javadocJar is built from ScalaDoc"
      );
    }
    jar.setDescription(
      "Assembles a jar archive containing the ScalaDoc (Maven Central -javadoc classifier)."
    );
  }

  private static void configureScalaDocJar(Project project, Jar jar) {
    jar.setGroup("build");
    jar.setDescription(
      "Assembles a jar archive containing the ScalaDoc (Maven Central -javadoc classifier)."
    );
    jar.from(project.getTasks().named("scaladoc"));
    jar.getArchiveClassifier().set("javadoc");
  }

  /**
   * Isolated fallback for a {@code javadocJar} that {@code withJavadocJar()} already created.
   * Gradle has no public setter for that CopySpec source.
   */
  private static final class JavadocJarCopySpec {
    private JavadocJarCopySpec() {
    }

    static boolean sourcesInclude(Jar jar, String taskName) {
      try {
        return sourcesInclude(jar.getRootSpec(), taskName);
      } catch (RuntimeException failure) {
        throw internalShapeChanged(failure);
      }
    }

    static boolean retargetJavadoc(Jar jar, Object scaladoc) {
      try {
        return retargetJavadoc(jar.getRootSpec(), scaladoc);
      } catch (RuntimeException failure) {
        throw internalShapeChanged(failure);
      }
    }

    private static GradleException internalShapeChanged(RuntimeException failure) {
      return new GradleException(
        "Apply scala before org.podval.conventions.publish so javadocJar is built from ScalaDoc",
        failure
      );
    }

    private static ConfigurableFileCollection sourcePaths(DefaultCopySpec spec) {
      return (ConfigurableFileCollection) spec.getSourceRootsForThisSpec();
    }

    private static boolean sourcesInclude(CopySpecInternal spec, String taskName) {
      if (spec instanceof DefaultCopySpec copy && namesTask(sourcePaths(copy).getFrom(), taskName)) {
        return true;
      }
      for (CopySpecInternal child : spec.getChildren()) {
        if (sourcesInclude(child, taskName)) {
          return true;
        }
      }
      return false;
    }

    private static boolean retargetJavadoc(CopySpecInternal spec, Object scaladoc) {
      if (spec instanceof DefaultCopySpec copy) {
        ConfigurableFileCollection sources = sourcePaths(copy);
        if (namesTask(sources.getFrom(), "javadoc")) {
          sources.setFrom(scaladoc);
          return true;
        }
      }
      for (CopySpecInternal child : spec.getChildren()) {
        if (retargetJavadoc(child, scaladoc)) {
          return true;
        }
      }
      return false;
    }

    private static boolean namesTask(Set<Object> paths, String taskName) {
      for (Object path : paths) {
        if (taskName.equals(taskNameOf(path))) {
          return true;
        }
      }
      return false;
    }

    private static String taskNameOf(Object path) {
      if (path instanceof Task task) {
        return task.getName();
      }
      if (path instanceof TaskProvider<?> provider) {
        return provider.getName();
      }
      return null;
    }
  }

  private static void configureJava(Project project, PublishExtension extension) {
    JavaPluginExtension java = project.getExtensions().getByType(JavaPluginExtension.class);
    java.withSourcesJar();
    project.getTasks().named(JavaPlugin.JAR_TASK_NAME, Jar.class, jar -> {
      jar.setDuplicatesStrategy(DuplicatesStrategy.EXCLUDE);
      Provider<String> vendor = extension.getOrgName();
      Provider<String> implVersion = jar.getArchiveVersion();
      Provider<String> title = extension.getName();
      jar.doFirst(task -> {
        String orgName = vendor.getOrNull();
        if (orgName == null) {
          throw new GradleException("podvalPublish.orgName is required");
        }
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("Implementation-Title", title.get());
        attributes.put("Implementation-Version", implVersion.get());
        attributes.put("Implementation-Vendor", orgName);
        ((Jar) task).getManifest().attributes(attributes);
      });
    });
  }

  private static void configurePublishing(
    Project project,
    PublishExtension extension,
    Provider<GitHubRepository> gitHubRepository
  ) {
    PublishingExtension publishing = project.getExtensions().getByType(PublishingExtension.class);
    publishing.getPublications().withType(MavenPublication.class).configureEach(publication ->
      configurePom(publication, extension, project, gitHubRepository)
    );
  }

  private void maybeCreateLibraryPublication(Project project) {
    if (project.getPluginManager().hasPlugin(JAVA_GRADLE_PLUGIN_ID)) {
      return;
    }
    PublishingExtension publishing = project.getExtensions().getByType(PublishingExtension.class);
    if (publishing.getPublications().findByName(LIBRARY_PUBLICATION) != null) {
      return;
    }
    SoftwareComponent component = project.getComponents().findByName("java");
    if (component == null) {
      return;
    }
    publishing.getPublications().create(LIBRARY_PUBLICATION, MavenPublication.class, publication ->
      publication.from(component)
    );
    createdLibrary = true;
  }

  private void rejectLateGradlePlugin(Project project) {
    if (createdLibrary) {
      throw new GradleException(
        "Apply java-gradle-plugin or com.gradle.plugin-publish before org.podval.conventions.publish"
      );
    }
  }

  private static void configurePom(
    MavenPublication publication,
    PublishExtension extension,
    Project project,
    Provider<GitHubRepository> gitHubRepository
  ) {
    Provider<String> gitHubRepositoryUrl = gitHubRepository.map(GitHubRepository::httpsUrl);
    Provider<String> orgName = required(project, extension.getOrgName(), "orgName");
    Provider<String> orgUrl = required(project, extension.getOrgUrl(), "orgUrl");
    publication.getPom().getName().set(extension.getName());
    publication.getPom().getDescription().set(project.provider(project::getDescription));
    publication.getPom().getUrl().set(gitHubRepositoryUrl);
    publication.getPom().getInceptionYear().convention(extension.getInceptionYear());
    publication.getPom().scm(scm -> {
      scm.getUrl().set(gitHubRepositoryUrl);
      scm.getConnection().set(gitHubRepository.map(repo ->
        "scm:git:" + repo.httpsUrl() + ".git"
      ));
      scm.getDeveloperConnection().set(gitHubRepository.map(repo ->
        "scm:git:ssh://git@github.com/" + repo.owner() + "/" + repo.name() + ".git"
      ));
    });
    publication.getPom().issueManagement(issues -> {
      issues.getSystem().set("GitHub");
      issues.getUrl().set(gitHubRepositoryUrl.map(url -> url + "/issues"));
    });
    publication.getPom().ciManagement(ci -> {
      ci.getSystem().set("GitHub Actions");
      ci.getUrl().set(gitHubRepositoryUrl.map(url -> url + "/actions"));
    });
    publication.getPom().licenses(licenses -> licenses.license(license -> {
      license.getName().set("Apache-2.0");
      license.getUrl().set("https://www.apache.org/licenses/LICENSE-2.0.txt");
    }));
    publication.getPom().organization(organization -> {
      organization.getName().set(orgName);
      organization.getUrl().set(orgUrl);
    });
    publication.getPom().developers(developers -> developers.developer(developer -> {
      developer.getId().set(required(project, extension.getDeveloperId(), "developerId"));
      developer.getName().set(required(project, extension.getDeveloperName(), "developerName"));
      developer.getEmail().set(required(project, extension.getDeveloperEmail(), "developerEmail"));
      developer.getUrl().set(required(project, extension.getDeveloperUrl(), "developerUrl"));
      developer.getOrganization().set(orgName);
      developer.getOrganizationUrl().set(orgUrl);
      developer.getTimezone().set(extension.getDeveloperTimezone());
    }));
  }

  private static Provider<String> required(Project project, Provider<String> value, String field) {
    return value.orElse(project.getProviders().provider(() -> {
      throw new GradleException("podvalPublish." + field + " is required");
    }));
  }

  private static void configureGradlePluginMetadata(
    Project project,
    Provider<GitHubRepository> gitHubRepository
  ) {
    GradlePluginDevelopmentExtension gradlePlugin =
      project.getExtensions().getByType(GradlePluginDevelopmentExtension.class);
    Provider<String> gitHubRepositoryUrl = gitHubRepository.map(GitHubRepository::httpsUrl);
    gradlePlugin.getWebsite().set(gitHubRepositoryUrl);
    gradlePlugin.getVcsUrl().set(gitHubRepositoryUrl.map(url -> url + ".git"));
  }

  private static void configureSigning(Project project) {
    if (!project.getPluginManager().hasPlugin("maven-publish")) {
      project.getPluginManager().withPlugin("maven-publish", unused -> configureSigning(project));
      return;
    }
    SigningExtension signing = project.getExtensions().getByType(SigningExtension.class);
    Provider<String> key = project.getProviders().gradleProperty("signingKey");
    Provider<String> password = project.getProviders().gradleProperty("signingPassword");
    signing.setRequired(key.isPresent());
    signing.useInMemoryPgpKeys(key.getOrNull(), password.getOrNull());
    PublishingExtension publishing = project.getExtensions().getByType(PublishingExtension.class);
    signing.sign(publishing.getPublications());
  }
}
