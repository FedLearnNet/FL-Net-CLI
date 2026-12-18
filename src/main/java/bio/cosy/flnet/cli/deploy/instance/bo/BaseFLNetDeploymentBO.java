package bio.cosy.flnet.cli.deploy.instance.bo;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.base.deployment.DeploymentRuntime;
import bio.cosy.flnet.cli.base.deployment.GeneratedSecret;
import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.deploy.backup.BackupBO;
import bio.cosy.flnet.cli.deploy.backup.BackupHelper;
import bio.cosy.flnet.cli.deploy.bundle.DeploymentBundleBO;
import bio.cosy.flnet.cli.deploy.bundle.InstallResult;
import bio.cosy.flnet.cli.deploy.init.PortPlanner;
import bio.cosy.flnet.cli.deploy.runtime.kubernetes.KubernetesHelper;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.VersionProvider;
import bio.cosy.flnet.cli.network.FLNetNetworkBO;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.inject.Inject;
import jakarta.validation.Validator;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public abstract class BaseFLNetDeploymentBO<T extends BaseFLNetDeployableInstance> {

    @Inject
    protected FLNetCliConfig config;

    @Inject
    FLNetDeploymentsBO deploymentsBO;

    @Inject
    Validator validator;

    @Inject
    protected FLNetNetworkBO networkBO;

    @Inject
    protected FileBO fileBO;

    @Inject
    DeploymentBundleBO bundleBO;

    @Inject
    KubernetesHelper kubernetesHelper;

    @Inject
    InstanceLinkBO linkBO;

    public abstract DeploymentKind kind();

    protected abstract T create();

    public abstract FLNetCliConfig.DeploymentSettings settings();

    protected void afterLoad(T instance) {
    }

    public Path home() {
        return config.home()
                .map(h -> Path.of(h).toAbsolutePath().normalize())
                .orElse(Path.of(System.getProperty("user.home"), "fl-net"));
    }

    public Path instancesDir() {
        return home().resolve(kind().folder());
    }

    public String projectName(String instanceName) {
        String base = settings().projectName();
        return BaseFLNetDeployableInstance.DEFAULT_NAME.equals(instanceName) ? base : base + "-" + instanceName;
    }

    public T newInstance(String name, Path directory) {
        T instance = create();
        instance.setImageTag(networkBO.imageTag());
        instance.setKeycloakAdminUsername(settings().keycloakAdminUsername());
        instance.setName(name);
        instance.setDirectory(directory);
        instance.setProjectName(projectName(name));
        // a new deployment needs none of the migrations up to this flnet
        instance.setFlnetVersion(VersionProvider.release().map(Object::toString).orElse(null));
        return instance;
    }

    // as written, e.g. to show values the model does not know
    public Map<String, String> env(BaseFLNetDeployableInstance instance) {
        return fileBO.readEnv(instance.getEnvFile());
    }

    public T load(Path directory, String fallbackName) {
        T instance = newInstance(fallbackName, directory);
        instance.fromEnv(fileBO.readEnv(instance.getEnvFile()));
        Map<String, Map<String, String>> secrets = new LinkedHashMap<>();
        for (String file : instance.getSecretFileNames()) {
            secrets.put(file, fileBO.readEnv(instance.getSecretsDirectory().resolve(file)));
        }
        instance.fromSecretFiles(secrets);
        instance.setInitialized(fileBO.isFile(instance.getEnvFile()) && fileBO.isFile(instance.getComposeFile()));
        afterLoad(instance);
        return instance;
    }

    // a deployment by its directory only, e.g. for --dir
    public T loadInitialized(Path directory) {
        T instance = load(directory, directory.getFileName().toString());
        instance.requireInitialized();
        return instance;
    }

    /**
     * Loaded again after a migration: the model of this flnet reads the migrated files, notes its release as the one migrated
     * to and writes them in its form. An imageTag of null keeps the one in the files.
     */
    public T saveMigrated(Path directory, String imageTag, boolean refreshFiles) {
        T instance = loadInitialized(directory);
        if (imageTag != null) {
            instance.useImageTag(imageTag);
        }
        VersionProvider.release().ifPresent(release -> instance.setFlnetVersion(release.toString()));
        save(instance, refreshFiles, null);
        return instance;
    }

    public List<T> list() {
        return fileBO.list(instancesDir()).stream()
                .filter(entry -> fileBO.isFile(entry.resolve(".env")))
                .map(entry -> {
                    T instance = load(fileBO.realPath(entry), entry.getFileName().toString());
                    // the link name is what users type, even if .env says otherwise
                    instance.setName(entry.getFileName().toString());
                    return instance;
                })
                .sorted(Comparator.comparing(T::getName))
                .toList();
    }

    public PortPlanner portPlanner(T instance) {
        List<BaseFLNetDeployableInstance> others = deploymentsBO.listAll().stream()
                .filter(other -> !(other.getKind() == instance.getKind() && other.getName().equals(instance.getName())))
                .toList();
        return new PortPlanner(instance, others);
    }

    public InstallResult save(T instance, boolean refreshFiles, Path bundleDir) {
        InstallResult files = write(instance, refreshFiles, bundleDir);
        linkBO.register(this, instance);
        return files;
    }

    /**
     * Files, secrets and .env of the instance, without registering it, e.g. for a copy of a deployment.
     */
    public InstallResult write(T instance, boolean refreshFiles, Path bundleDir) {
        instance.requireValid(validator);
        InstallResult files = bundleBO.install(kind(), instance.getDirectory(), bundleDir, refreshFiles);
        if (!BaseFLNetDeployableInstance.DEFAULT_NAME.equals(instance.getName())) {
            bundleBO.requireScopedContainerNames(instance);
        }
        instance.toSecretFiles().forEach((file, variables) -> fileBO.writeEnv(instance.getSecretsDirectory().resolve(file), variables));
        fileBO.writeEnv(instance.getEnvFile(), instance.toEnv(), instance.envComments());
        if (instance.getRuntime() == DeploymentRuntime.KUBERNETES) {
            files = files.and(kubernetesHelper.write(instance, bundleDir, refreshFiles));
        }
        // mounted into orch-api; created here, else docker creates them owned by root
        fileBO.createOwnerOnlyDirectory(instance.resolve(BackupHelper.DIRECTORY));
        fileBO.createOwnerOnlyDirectory(instance.resolve(BackupBO.UPDATES_DIRECTORY));
        instance.setInitialized(true);
        afterSave(instance);
        return files;
    }

    protected void afterSave(T instance) {
    }

    /**
     * Generates the missing secrets, all for a new deployment. Some of a deployment that ran would no longer match its
     * databases and the cross references between the files (e.g. DATABASE_API_SECRET), except those added later.
     */
    public boolean ensureSecrets(T instance) {
        List<GeneratedSecret> missing = instance.getMissingSecrets();
        if (missing.isEmpty()) {
            return false;
        }
        if (missing.size() < instance.getGeneratedSecrets().size() && !missing.stream().allMatch(GeneratedSecret::addedLater)) {
            throw new CliException("Only some secrets exist in " + instance.getSecretsDirectory() + " (missing: "
                    + missing.stream().map(secret -> secret.file() + " " + secret.key()).collect(Collectors.joining(", "))
                    + "). Restore them, or start over without data: '" + kind().command("clean --purge") + "'.", CliException.ENVIRONMENT);
        }
        instance.generateSecrets(config.secrets().length(), config.secrets().adminPasswordLength());
        return true;
    }

    // e.g. 'flnet client up --name a', without --name for the only instance
    public String command(BaseFLNetDeployableInstance instance, String subcommand) {
        return kind().command(subcommand) + nameFlag(instance);
    }

    public String nameFlag(BaseFLNetDeployableInstance instance) {
        List<T> all = list();
        boolean only = all.size() == 1 && all.getFirst().getName().equals(instance.getName());
        return only ? "" : " --name " + instance.getName();
    }

    protected static String smtpStatus(BaseFLNetDeployableInstance instance) {
        if (!instance.getSmtp().isEnabled()) {
            return "SMTP: not configured, Keycloak can't send mails (verify email, password reset). Configure it with 'init --smtp-host <host>'.";
        }
        return "SMTP: " + instance.getSmtp().getHost() + ":" + instance.getSmtp().getPort() + ". Keycloak only applies it when it imports "
                + "the realm (fresh Keycloak volume). For an existing realm set it in the admin console: Realm settings > Email.";
    }
}
