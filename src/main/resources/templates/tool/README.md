# {tool.name}

{tool.description}

A FL-Net tool of type `{tool.type}`{#if tool.federated} with federated learning support ({tool.communicationEngineCliName}){/if}, built on the
[FL-Net Python Tool API](https://pypi.org/project/FL-Net-Python-Tool-API/) (`pyfedappwrap`).
Generated with `flnet tool create`.

## Quick start

```bash
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
python main.py
```

`main.py` starts the engine and connects to the platform configured in `.env`
(`{tool.platformUrl}`). Set `APP_ID` in `.env` to the id of your tool on the platform first.
{#if tool.hasInputs}
Sample input data for local runs lives in `data/`.
{/if}

## Project structure

{#if tool.flower}
```
├─ flower_app/                       # Flower App bundle - a normal Flower project
│  ├─ pyproject.toml                 # Flower App config: [tool.flwr.app.components], run config
│  └─ {tool.pythonPackage}/
│     ├─ server_app.py               # ServerApp: aggregates the clients' local results
│     ├─ client_app.py               # ClientApp: trains/evaluates on this site's own data
│     └─ task.py                     # Shared helpers (model init, where to save the result)
├─ main.py           # Registers flower_app/ with the engine and starts it
├─ app.yml           # Tool metadata and configuration for the platform
├─ requirements.txt  # Python dependencies (flwr + flower_app/'s own deps, baked into the image)
├─ .env              # Local settings (APP_ID, platform URLs), not committed
└─ Dockerfile        # Container image used by the platform
```
{#else}
```
├─ app.py            # Your tool: {tool.className}
{#if tool.federated}
├─ aggregator.py     # Combines the results of all clients
{/if}
{#if tool.hasConfigModule}
├─ config.py         # Hyperparameter, input and output schemas (Pydantic)
{/if}
├─ main.py           # Registers the tool with the engine and starts it
├─ app.yml           # Tool metadata and configuration for the platform
├─ requirements.txt  # Python dependencies
├─ data/             # Sample input data for local testing
├─ .env              # Local settings (APP_ID, platform URLs), not committed
└─ Dockerfile        # Container image used by the platform
```
{/if}

{#if tool.flower}
## Core concepts

This is a normal [Flower](https://flower.ai) app - FL-Net just starts and supervises it for you:

- **`server_app.py`**: your `ServerApp`, decides what happens each round (aggregation strategy,
  number of rounds via `context.run_config["num-server-rounds"]`) and saves the final model.
- **`client_app.py`**: your `ClientApp`, trains/evaluates on this site's own local data - only
  what it returns (e.g. updated weights, metrics) ever leaves the site, never the raw data.
- **`task.py`**: shared helpers - `get_initial_model()`, `input_path()` (this site's data for
  an `app.yml` input, for `client_app.py`) and `model_dir()` (where `server_app.py` should save
  the result, so FL-Net's own model storage can pick it up).
- **Input data**: before a clinic's container starts, FL-Net exports the data the clinic approved
  for the training into its data directory (`DATA_DIR`, `/mnt/input`) as `<input name>.<type>`
  per `app.yml`'s `config.input`, e.g. `input.csv`; `input_path("input")` returns that path.
  When you run the tool locally, it's `./data/`.
- `flower_app/pyproject.toml`'s `[tool.flwr.app.config]` holds run config, the same way
  `app.yml`'s `config.hyperparams` does for an FL-Net tool - add your own tool's settings there.

See [Flower's own docs](https://flower.ai/docs/framework/) for how to write real `ServerApp`/
`ClientApp` logic (strategies, `Message`/`Context`/`ArrayRecord`, etc.) - FL-Net only handles
starting the SuperLink/SuperNode and reporting status back to the platform.

## Logging and metrics

Use Flower's own logging; FL-Net's `send_metric`/`self.logger` (`BaseApp`'s) don't apply here,
since the ServerApp/ClientApp aren't `BaseApp` subclasses.
{#else}
## Core concepts

The framework loads and validates hyperparameters into `self.config`, parses the input into
the input schema and turns your output into results:

- **Hyperparameters** (`MyAppConfig`): e.g. `self.config.{#if tool.hyperparams.isEmpty}<name>{#else}{tool.hyperparams.get(0).name}{/if}`.
- **Input** (`MyAppInputConfig`): tabular files (CSV, TSV) arrive as `pandas.DataFrame`, other files as paths.
- **Output** (`MyAppOutputConfig`): `Path` values are uploaded as files, `pandas.DataFrame` values are
  serialized and uploaded, primitive values stay in the JSON result.

Keep `config.py` and the `config` section of `app.yml` in sync: every field needs an entry in both.

## Logging and metrics

```python
self.logger.info("Training")
self.send_metric("loss", 0.42, x=epoch)   # name, value, optional x (e.g. step or epoch)
```
{#if tool.federated}

## Federated learning

Every participating site runs `run_train` on its own data and sends a local result to the aggregator
with `self.communicator.send_data_to_aggregator(...)`. The aggregator registered in `main.py` combines
all results in `MeanAggregator.aggregate` and returns the global result, which every client receives
with `self.communicator.await_data_from_aggregator(...)`. Only these intermediate results leave a site,
never the raw data.
{/if}
{/if}
{#if tool.type == "DATA_TRANSFORMATION"}

## Data transformation

- **Single value transformation**: `transform(self, value: str) -> str`, applied to each value of a column.
- **Row transformation**: `transform(self, value: dict) -> dict`, applied to each row; use static keys.
{/if}
{#if tool.type == "EXTRACTOR"}

## Extractor

An extractor has no input. It reads data from a source such as a database and returns it in a structured format.
{/if}

## Build the image

```bash
docker build -t {tool.slug} .
```

Publish the tool on the platform to have it built, tested and scanned by the FL-Net tool build pipeline.
See the [tool developer documentation](https://federated-learning.net/documentation/docs/tool-dev/create-tool).
