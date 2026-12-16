# flnet: the FL-Net command line

`flnet` sets up and operates [FL-Net](https://federated-learning.net/documentation/) deployments and
scaffolds new FL-Net tools, as a single binary without Python, git or a JDK on the target machine.

```
flnet client   init | certs | list | info | up | down | pull | stop | restart | clean | status | logs | compose | backup | restore | migrate    run a site that joins a network
flnet upgrade  [prepare | apply | rollback --dir <dir>]    check for a newer flnet; upgrade a client or platform to its version
flnet backup   --dir <dir> [--all]                         back up a client or platform by its directory
flnet restore  <backup> --dir <dir>                        put a backup back and start it again
flnet platform init | list | info | up | down | pull | stop | restart | clean | status | logs | compose | backup | restore | migrate           run your own network platform
flnet list                                                 all clients and platforms on this machine
flnet tool     create <name>                               start a new tool project
flnet doctor                                               check docker, docker compose, kubectl, openssl
flnet generate-completion                                  bash/zsh completion script
```

## Install

Linux and macOS (x86_64, arm64):

```bash
curl -fsSL https://raw.githubusercontent.com/FedLearnNet/FL-Net-CLI/main/install.sh | sh
```

The script downloads the native binary for your platform from the GitHub release, verifies its
SHA-256 checksum and installs it to `~/.local/bin` (`/usr/local/bin` as root). Options:
`FLNET_VERSION=1.0.0`, `FLNET_INSTALL_DIR=/opt/bin`, `FLNET_DOWNLOAD_URL=https://mirror.internal/flnet`
(internal mirror holding the release assets and `SHA256SUMS`). `FLNET_VERSION=staging` installs the newest
build of `develop`. A release CLI deploys the images and frontend of its own version (e.g. `1.0.0`), a staging CLI
the `staging` images. Override either with `--image-tag` or `flnet.images.tag`.

```bash
# Example with all possible settings
curl -fsSL https://raw.githubusercontent.com/FedLearnNet/FL-Net-CLI/main/install.sh | FLNET_VERSION=1.0.0 FLNET_INSTALL_DIR=/opt/bin FLNET_DOWNLOAD_URL=https://mirror.internal/flnet sh
```

`flnet upgrade` tells you when a newer release exists and prints the install command for it
(release candidates `X.Y.Z.rcN` only when you run one).

Other platforms (e.g. Windows): download `flnet.jar` from the release page and run `java -jar flnet.jar` (Java 25+).

Shell completion: `source <(flnet generate-completion)` (add it to `~/.bashrc` / `~/.zshrc`).

## Set up a client

```bash
flnet doctor
flnet client init          # asks everything, explains every choice
flnet client certs         # only for --ssl self-signed
flnet client up
flnet client logs -f
```

The deployment lives in `~/fl-net/clients/default` (see [Several instances](#several-instances-on-one-machine)).
Re-running `flnet client init` reconfigures it: previous answers become the defaults, and the generated database and
Keycloak secrets are never changed. `--mode clean` regenerates them. That needs
`flnet client down --volumes`, which deletes all data, so both ask for confirmation.

## Set up a platform

```bash
flnet platform init --domain https://fl.example.org \
    --ssl-cert /etc/letsencrypt/live/fl.example.org/fullchain.pem \
    --ssl-key /etc/letsencrypt/live/fl.example.org/privkey.pem
flnet platform up
```

SapBERT embeddings (semantic ontology search in the data modeler) are optional and off by default. The model is not
shipped with FL-Net. To use it, provide a folder containing `sapbert.onnx` and `tokenizer.json`; it is mounted into
the datamodeler as is:

```bash
flnet platform init --sapbert --sapbert-dir /opt/sapbert
```

`--no-sapbert` turns it off again. Without it only the list search is available.

## Several instances on one machine

Every client and platform is a named instance in `$FLNET_HOME` (default `~/fl-net`):
`clients/<name>/` and `platforms/<name>/`. The first one is called `default`.

```bash
flnet client init                     # first client: 'default'
flnet client init                     # lists the existing clients, then asks for a name:
                                      #   existing name = reconfigure it, new name = add a client
flnet client init --name site-b       # the same, non-interactive
flnet list                            # all clients and platforms with address, ports and status
flnet client info                     # one client: its details; several: a table
flnet client up --name site-b         # with one client --name is optional; with several it asks (or fails in scripts)
```

- **Ports:** each instance gets free ports. The suggestion skips ports of all other clients and platforms and
  ports in use on the host, and an explicit `--port` that another instance uses is refused.
- **Isolation:** each instance is its own docker compose project (`fl-net-client`, `fl-net-client-site-b`, ...),
  so containers, volumes and networks never collide. An instance keeps its project name for its whole
  life, because its data volumes are bound to it.
- **Custom locations:** `--dir <path>` puts an instance somewhere else; it is linked into `$FLNET_HOME` so
  it still shows up in `list`.

## Configuration

Override defaults per machine in `~/.config/flnet/application.properties`, or with environment variables
(`flnet.client.port` → `FLNET_CLIENT_PORT`). `--help` on any command always shows the effective values.

For example, to offer your own network by name and make it the default:

```properties
flnet.networks.hospital.name=Hospital Net
flnet.networks.hospital.order=0
flnet.networks.hospital.platform-url=https://fl.hospital.example
flnet.networks.hospital.relay-port=9150
flnet.networks.hospital.client-auth=true
flnet.networks.hospital.frontend=fl-net
flnet.client.default-network=hospital
```

Then `flnet client init --network hospital` joins it. The instances home can be moved with `$FLNET_HOME`.

Platform and client web addresses use `http://host[:port]` or `https://host[:port]`, with an optional
trailing `/`. Hosts can be domain names (including punycode), `localhost`, or dotted-quad IPv4 addresses.

## Generate a docker compose file

`init` writes a regular docker compose project (`docker-compose.yml`, `.env`, `env/*.env`, nginx and
Keycloak files) that `flnet … up` or plain `docker compose up -d` runs. If you manage stacks elsewhere
(Portainer, Komodo, your own tooling) or want to review the effective setup, generate one standalone file:

```bash
flnet client compose                                   # <dir>/docker-compose.generated.yml
flnet platform compose -o stack.yml
flnet client init --compose                            # generate it right after init
flnet client compose -o - --keep-variables > share.yml # without secrets, to stdout
```

By default every value from `.env` and `env/*.env` is inlined, **including all secrets**, so the file
is written with owner-only permissions. `--keep-variables` keeps `${VAR}` references and `env_file`
entries instead, so the file contains no secrets. Needs the Docker CLI with the compose plugin, but
not a running daemon. Re-run it after every `init`.

## Backup and restore

```bash
flnet client backup                       # databases only, backups/backup_<date>_<time> (UTC)
flnet client backup --all before-update   # also configuration and secrets, with a name
flnet backup --dir ~/fl-net/clients/default --all   # the same by directory, as the Admin Center runs it
flnet client restore before-update        # asks first; --yes in scripts; starts it again
flnet restore before-update --dir ~/fl-net/clients/default   # the same by directory
```

A backup is a dump of every Postgres service, found by `POSTGRES_DB` and `POSTGRES_USER` in the compose file; with
`--all` also a copy of the deployment directory (including `.env` and the secrets in `env/`). The deployment has to
run for the dumps. `restore` puts the databases, and the files if the backup has them, back; everything written since
the backup is lost. A backup of only the databases is not restored into an older version. Afterwards the deployment
is started again (`--wait-timeout`). A failed backup keeps only its `backup.json` with the reason; it and an
interrupted one are never restored and are removed by the next `backup`. Upgrades always back up everything.

## Upgrade

```bash
flnet upgrade prepare --dir ~/fl-net/clients/default    # pulls the images of this flnet's version, all keeps running
flnet upgrade apply --dir ~/fl-net/clients/default      # backup, new files and .env, start; back to the backup on failure
flnet upgrade rollback --dir ~/fl-net/clients/default   # back to the backup of the last upgrade
```

A deployment upgrades to the version of the `flnet` that runs the command. `apply` waits until every service is
healthy (`--wait-timeout`) and keeps the backups of the last two upgrades in `backups/upgrade_*`; the state is in
`updates/state.json`. An interrupted upgrade is rolled back by the next run. `apply` also runs the migration steps of
the releases in between (see below): in a terminal it asks for each before the backup, `--yes` takes all,
`--skip-keycloak` leaves the realm. The Admin Center runs the same in the `ghcr.io/fedlearnnet/fl-net-cli/flnet`
image, started by orch-api, and takes all steps.

## Migrations

Each deployment records in `FLNET_VERSION` (`.env`) the release it is migrated to. `migrate` runs the steps of every
newer release up to the one of this flnet (a `1.3.0.dev` build counts as `1.3.0`), asking for each, and then brings
the Keycloak realm to `keycloak-realms/realm-export.json`:

```bash
flnet client migrate --dry-run        # list the steps and the realm changes
flnet client migrate                  # asks for each step; --yes takes all
flnet client migrate --from 1.1.0     # e.g. a deployment from before FLNET_VERSION, or to see skipped steps again
```

Steps that change files (`.env`, `env/*.env`) run first, then the deployment starts, then commands in its services and
the realm. The deployment runs afterwards. Without `FLNET_VERSION`, the release of its images is used; a `staging` or
`latest` deployment needs `--from`. The steps of a release live in
[`src/main/resources/migrations/<release>/steps.json`](src/main/resources/migrations/README.md).

Keycloak imports the realm file only into a new database, so changes of later versions (password policy, brute force
protection, new clients or roles) never reach an existing deployment on their own. Changed realm settings (top-level values, `attributes`, `browserSecurityHeaders`) are updated, missing clients, roles,
groups and users added. Existing users, passwords, client secrets and everything else stay as they are. It runs
`kcadm.sh` in the running `keycloak` container as `KC_BOOTSTRAP_ADMIN_USERNAME` from `env/keycloak-secrets.env`,
which therefore has to be an admin of the master realm.

## Runtimes: Docker, DinD, Kubernetes

By default the services run on the Docker of this machine. `init` can put an instance into its own Docker daemon:

```bash
flnet client init --dind          # privileged docker:dind container on this machine
flnet client init --kubernetes    # privileged docker:dind pod in the current kubectl context
flnet client init --runtime docker
```

Every other command stays the same: `up`, `logs`, `backup`, ... run `docker compose` inside the box, so the stack,
orch-api and the tool containers it starts are the same as on Docker. The runtime is `FLNET_RUNTIME` in `.env`;
`list` and `info` show it. Switching an existing instance asks first and starts with empty databases; take the data
along with `backup` and `restore`.

- **DinD**: container `<project>-dind` with the deployment directory and outside certificate/SapBERT paths mounted at
  the same paths, and its daemon data in the volume of the same name. It publishes the ports of the instance. `down`
  removes the container and keeps the volume; `down --volumes` and `clean` remove the volume too, with all data and
  images. The Admin Center updater works as on Docker.
- **Kubernetes**: namespace, StatefulSet and Service named after the compose project. One volume
  (`flnet.kubernetes.storage`, default 50Gi) holds the daemon data and a copy of the deployment directory, which every
  `up` refreshes (backups stay on this machine). The Service is a `LoadBalancer`, or `ClusterIP` when the instance
  listens on 127.0.0.1 only (`kubectl port-forward`). The namespace allows privileged pods (pod security admission
  `privileged`), which the cluster has to permit. The Admin Center updater is off, upgrade with `flnet upgrade` from
  this machine. `down` deletes the StatefulSet and Service and keeps the volume; `clean` deletes the namespace.

```properties
flnet.dind.image=docker:29-dind
flnet.kubernetes.context=my-cluster
flnet.kubernetes.storage=100Gi
flnet.kubernetes.storage-class=fast
flnet.kubernetes.service-type=NodePort
```

## Scripted / unattended installs

Every question has a flag (`flnet client init --help`). With `--no-input`, or when no terminal is attached,
nothing is asked: defaults are used, and a missing required value fails with the name of its flag.
`--yes` confirms risky steps. Secrets are never passed as flags. The platform password comes from
`--platform-password-file` or `$FLNET_PLATFORM_PASSWORD`, the SMTP password is asked or taken from
`$FLNET_SMTP_PASSWORD`.

```bash
FLNET_PLATFORM_PASSWORD="$(cat /run/secrets/flnet)" flnet client init --no-input \
    --network custom --platform-url https://fl.example.org --platform-relay-port 9150 \
    --platform-username site-a --listen 0.0.0.0 --domain https://flnet.site-a.org \
    --ssl provided --ssl-cert /etc/ssl/site-a/fullchain.pem --ssl-key /etc/ssl/site-a/privkey.pem
```

Exit codes: `0` success, `1` failure, `2` invalid or missing input, `3` environment not ready
(docker missing, directory not initialized, certificate missing), `130` aborted.

## Create a tool

```bash
flnet tool create "Random Forest"                                  # asks for type and description
flnet tool create fed-mean --type analysis --federated --app-id 42
flnet tool create cleaner --type pre-processing --no-input
```

Types: `analysis` (optionally `--federated`: client app plus aggregator), `pre-processing`, `post-processing`,
`evaluation`, `self-learned`, `data-transformation`, `extractor`, `export`. The project contains `app.py`,
`config.py`, `main.py`, `app.yml`, `.env`, `requirements.txt`, `Dockerfile`, a README and sample data.
`config.py` and `app.yml` declare the same example fields, so every generated project runs as is:

```bash
cd random-forest && python3 -m venv .venv && . .venv/bin/activate && pip install -r requirements.txt
TEST_MODE=true python main.py      # offline run with generated test data
```

---

Building from source, architecture and the release process: see [CONTRIBUTING.md](CONTRIBUTING.md).
