# Migrations

`flnet <kind> migrate` and `flnet upgrade apply` run the steps of every release after the
one a deployment has (`FLNET_VERSION` in its `.env`) up to the release of the running flnet.
A develop build `1.3.0.dev` counts as `1.3.0`. Each step is asked for in a terminal; without
one (Admin Center) or with `--yes` all of them run. The Keycloak realm is compared with
`keycloak-realms/realm-export.json` on every migration and needs no step.

One folder per release, named after it, with a `steps.json`:

```
migrations/
  1.3.0/
    steps.json
    fix-cohorts.sql
```

```json
[
  {
    "type": "env",
    "kind": "client",
    "description": "Rename ORCH_URL to ORCH_API_URL",
    "file": ".env",
    "rename": {"ORCH_URL": "ORCH_API_URL"},
    "add": {"NEW_SETTING": "value kept by existing deployments"},
    "set": {"SOME_SETTING": "overwritten"},
    "remove": ["OLD_SETTING"]
  },
  {
    "type": "exec",
    "description": "Remove orphaned cohort rows",
    "service": "orch-api-db",
    "command": ["sh", "-c", "psql -v ON_ERROR_STOP=1 -U \"$POSTGRES_USER\" -d \"$POSTGRES_DB\""],
    "script": "fix-cohorts.sql"
  }
]
```

- `type`: `env` changes a file of the deployment (`file`, default `.env`, e.g. `env/orch-secrets.env`)
  before it starts with the new release; `exec` runs `docker compose exec -T <service> <command>`
  once the services are healthy, with `script` from this folder as stdin.
- `kind`: `client` or `platform`; unset for both.
- `.env` is written again from the settings flnet knows, so `env` steps are for renaming, values
  that differ from the new default, and removals; a new setting with a default needs no step.
- Steps run in release order and, within a release, in file order: all `env` steps first, then
  the start, then `exec` steps and the Keycloak realm.
