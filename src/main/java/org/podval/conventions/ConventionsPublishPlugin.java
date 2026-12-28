package org.podval.conventions;

import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.component.SoftwareComponent;
import org.gradle.api.file.DuplicatesStrategy;
import org.gradle.api.plugins.BasePluginExtension;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.publish.PublishingExtension;
import org.gradle.api.publish.maven.MavenPublication;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.bundling.Jar;
import org.gradle.language.base.plugins.LifecycleBasePlugin;
import org.gradle.plugin.devel.GradlePluginDevelopmentExtension;
import org.gradle.plugins.signing.SigningExtension;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Publishing: sources jar, jar duplicates/manifest, Maven publication POM, in-memory signing.
 * In {@code afterEvaluate}: ScalaDoc {@code javadocJar} before {@code withJavadocJar()}, then a
 * {@code library} publication when {@code java} is present and {@code java-gradle-plugin} is not.
 * Applying {@code java-gradle-plugin} from a later {@code afterEvaluate} after that publication
 * was created fails.
 * Applies {@code maven-publish} and {@code signing}. Does not apply {@code java} or {@code scala}.
 */
public final class ConventionsPublishPlugin implements Plugin<Project> {
  public static final String PLUGIN_ID = "org.podval.conventions.publish";
  public static final String EXTENSION_NAME = PublishExtension.NAME;
  public static final String LIBRARY_PUBLICATION = "library";
  public static final String JAVA_GRADLE_PLUGIN_ID = "java-gradle-plugin";

  @Override
  public void apply(Project project) {
    boolean[] createdLibrary = { false };
    PublishExtension extension = project.getExtensions().create(PublishExtension.NAME, PublishExtension.class);
    // Realized when the POM or the jar manifest is written, after base.archivesName is set.
    // The default archivesName is the project name.
    extension.getName().convention(project.provider(() -> {
      BasePluginExtension base = project.getExtensions().findByType(BasePluginExtension.class);
      if (base == null) {
        return project.getName();
      }
      return base.getArchivesName().get();
    }));
    Provider<String> gitHubRepositoryProperty = project.getProviders().gradleProperty("gitHubRepository");
    extension.getGitHubRepository().convention(gitHubRepositoryProperty);
    if (project != project.getRootProject()) {
      project.getRootProject().getPluginManager().withPlugin(PLUGIN_ID, unused -> {
        PublishExtension rootPublish =
          project.getRootProject().getExtensions().getByType(PublishExtension.class);
        extension.getGitHubRepository().convention(
          rootPublish.getGitHubRepository().orElse(gitHubRepositoryProperty)
        );
      });
    }
    Provider<GitHubRepository> gitHubRepository = extension.getGitHubRepository()
      .orElse(project.getProviders().provider(() -> {
        // gradleProperty stays changing, so configuration cache probes the orElse fallback
        // even when the property is present. Return it again instead of throwing.
        String value = extension.getGitHubRepository().getOrNull();
        if (value != null) {
          return value;
        }
        throw new GradleException(
          "podvalPublish.gitHubRepository is required (e.g. 'dubinsky/xml')"
        );
      }))
      .map(GitHubRepository::parse);
    configureIdentityConventions(project, extension);
    registerPublishValidation(project, extension, gitHubRepository);

    project.getPluginManager().withPlugin("java", unused -> configureJava(project, extension));
    project.getPluginManager().withPlugin("maven-publish", unused -> configurePublishing(project, extension, gitHubRepository));
    project.getPluginManager().withPlugin("signing", unused -> configureSigning(project));

    project.getPluginManager().apply("maven-publish");
    project.getPluginManager().apply("signing");

    project.getPluginManager().withPlugin(JAVA_GRADLE_PLUGIN_ID, unused -> {
      configureGradlePluginMetadata(project, gitHubRepository);
      rejectLateGradlePlugin(createdLibrary[0]);
    });

    project.afterEvaluate(ignored -> {
      if (project.getPluginManager().hasPlugin("scala")) {
        registerJavadocJarFromScalaDoc(project);
      }
      if (project.getPluginManager().hasPlugin("java")) {
        project.getExtensions().getByType(JavaPluginExtension.class).withJavadocJar();
      }
      if (project.getPluginManager().hasPlugin("java")) {
        if (maybeCreateLibraryPublication(project)) {
          createdLibrary[0] = true;
        }
      }
    });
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

  private static void configureJava(Project project, PublishExtension extension) {
    JavaPluginExtension java = project.getExtensions().getByType(JavaPluginExtension.class);
    java.withSourcesJar();
    project.getTasks().named(JavaPlugin.JAR_TASK_NAME, Jar.class, jar -> {
      jar.setDuplicatesStrategy(DuplicatesStrategy.EXCLUDE);
      Provider<String> vendor = required(project, extension.getOrgName(), "orgName");
      Provider<String> implVersion = jar.getArchiveVersion();
      Provider<String> title = extension.getName();
      jar.getInputs().property("podvalPublish.implementationTitle", title);
      jar.getInputs().property("podvalPublish.implementationVersion", implVersion);
      jar.getInputs().property("podvalPublish.implementationVendor", vendor);
      jar.doFirst(task -> {
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("Implementation-Title", title.get());
        attributes.put("Implementation-Version", implVersion.get());
        attributes.put("Implementation-Vendor", vendor.get());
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

  private static boolean maybeCreateLibraryPublication(Project project) {
    if (project.getPluginManager().hasPlugin(JAVA_GRADLE_PLUGIN_ID)) {
      return false;
    }
    PublishingExtension publishing = project.getExtensions().getByType(PublishingExtension.class);
    if (publishing.getPublications().findByName(LIBRARY_PUBLICATION) != null) {
      return false;
    }
    SoftwareComponent component = project.getComponents().findByName("java");
    if (component == null) {
      return false;
    }
    publishing.getPublications().create(LIBRARY_PUBLICATION, MavenPublication.class, publication ->
      publication.from(component)
    );
    return true;
  }

  private static void rejectLateGradlePlugin(boolean createdLibrary) {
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
    publication.getPom().getName().convention(extension.getName());
    publication.getPom().getDescription().convention(project.provider(project::getDescription));
    publication.getPom().getUrl().convention(gitHubRepositoryUrl);
    publication.getPom().getInceptionYear().convention(extension.getInceptionYear());
    publication.getPom().scm(scm -> {
      scm.getUrl().convention(gitHubRepositoryUrl);
      scm.getConnection().convention(gitHubRepository.map(repo ->
        "scm:git:" + repo.httpsUrl() + ".git"
      ));
      scm.getDeveloperConnection().convention(gitHubRepository.map(repo ->
        "scm:git:ssh://git@github.com/" + repo.owner() + "/" + repo.name() + ".git"
      ));
    });
    publication.getPom().issueManagement(issues -> {
      issues.getSystem().convention("GitHub");
      issues.getUrl().convention(gitHubRepositoryUrl.map(url -> url + "/issues"));
    });
    publication.getPom().ciManagement(ci -> {
      ci.getSystem().convention("GitHub Actions");
      ci.getUrl().convention(gitHubRepositoryUrl.map(url -> url + "/actions"));
    });
    publication.getPom().licenses(licenses -> licenses.license(license -> {
      license.getName().convention("Apache-2.0");
      license.getUrl().convention("https://www.apache.org/licenses/LICENSE-2.0.txt");
    }));
    publication.getPom().organization(organization -> {
      organization.getName().convention(orgName);
      organization.getUrl().convention(orgUrl);
    });
    publication.getPom().developers(developers -> developers.developer(developer -> {
      developer.getId().convention(required(project, extension.getDeveloperId(), "developerId"));
      developer.getName().convention(required(project, extension.getDeveloperName(), "developerName"));
      developer.getEmail().convention(required(project, extension.getDeveloperEmail(), "developerEmail"));
      developer.getUrl().convention(required(project, extension.getDeveloperUrl(), "developerUrl"));
      developer.getOrganization().convention(orgName);
      developer.getOrganizationUrl().convention(orgUrl);
      developer.getTimezone().convention(extension.getDeveloperTimezone());
    }));
  }

  private static void configureIdentityConventions(Project project, PublishExtension extension) {
    configureIdentityConvention(project, extension.getInceptionYear(), PublishExtension::getInceptionYear, "inceptionYear");
    configureIdentityConvention(project, extension.getOrgName(), PublishExtension::getOrgName, "orgName");
    configureIdentityConvention(project, extension.getOrgUrl(), PublishExtension::getOrgUrl, "orgUrl");
    configureIdentityConvention(project, extension.getDeveloperId(), PublishExtension::getDeveloperId, "developerId");
    configureIdentityConvention(project, extension.getDeveloperName(), PublishExtension::getDeveloperName, "developerName");
    configureIdentityConvention(project, extension.getDeveloperEmail(), PublishExtension::getDeveloperEmail, "developerEmail");
    configureIdentityConvention(project, extension.getDeveloperUrl(), PublishExtension::getDeveloperUrl, "developerUrl");
    configureIdentityConvention(project, extension.getDeveloperTimezone(), PublishExtension::getDeveloperTimezone, "developerTimezone");
  }

  private static void configureIdentityConvention(
    Project project,
    Property<String> property,
    Function<PublishExtension, Property<String>> getter,
    String field
  ) {
    Provider<String> fromProperty = project.getProviders().gradleProperty("podvalPublish." + field);
    property.convention(fromProperty);
    if (project != project.getRootProject()) {
      project.getRootProject().getPluginManager().withPlugin(PLUGIN_ID, unused -> {
        PublishExtension rootPublish =
          project.getRootProject().getExtensions().getByType(PublishExtension.class);
        property.convention(getter.apply(rootPublish).orElse(fromProperty));
      });
    }
  }

  private static void registerPublishValidation(
    Project project,
    PublishExtension extension,
    Provider<GitHubRepository> gitHubRepository
  ) {
    Provider<String> orgName = required(project, extension.getOrgName(), "orgName");
    Provider<String> orgUrl = required(project, extension.getOrgUrl(), "orgUrl");
    Provider<String> developerId = required(project, extension.getDeveloperId(), "developerId");
    Provider<String> developerName = required(project, extension.getDeveloperName(), "developerName");
    Provider<String> developerEmail = required(project, extension.getDeveloperEmail(), "developerEmail");
    Provider<String> developerUrl = required(project, extension.getDeveloperUrl(), "developerUrl");
    TaskProvider<?> validate = project.getTasks().register("validatePodvalPublish", task -> {
      task.setGroup(LifecycleBasePlugin.VERIFICATION_GROUP);
      task.setDescription("Validates required podvalPublish coordinates and identity fields.");
      task.doLast(ignored -> {
        gitHubRepository.get();
        orgName.get();
        orgUrl.get();
        developerId.get();
        developerName.get();
        developerEmail.get();
        developerUrl.get();
      });
    });
    project.getPluginManager().withPlugin("base", unused ->
      project.getTasks().named(LifecycleBasePlugin.CHECK_TASK_NAME, task -> task.dependsOn(validate))
    );
  }

  private static Provider<String> required(Project project, Provider<String> value, String field) {
    return value.map(v -> {
      if (v.isBlank()) {
        throw new GradleException("podvalPublish." + field + " is required");
      }
      return v;
    }).orElse(project.getProviders().provider(() -> {
      // gradleProperty stays changing, so configuration cache probes the orElse fallback
      // even when the property is present. Return it again instead of throwing.
      String present = value.getOrNull();
      if (present != null && !present.isBlank()) {
        return present;
      }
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
    gradlePlugin.getWebsite().convention(gitHubRepositoryUrl);
    gradlePlugin.getVcsUrl().convention(gitHubRepositoryUrl.map(url -> url + ".git"));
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
