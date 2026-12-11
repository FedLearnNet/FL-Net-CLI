"""Shared helpers for {tool.className}'s ServerApp and ClientApp."""

from pathlib import Path

import numpy as np

from pyfedappwrap.engine.config.system_config import system_settings


def get_initial_model() -> list[np.ndarray]:
    # TODO replace with your real model's initial weights
    return [np.zeros(3)]


def input_path(name: str, file_type: str = "csv") -> Path:
    """This site's file for the app.yml input `name` (`config.input`), for the ClientApp to read.

    Before the container starts, FL-Net exports the data the clinic approved for this training
    and stages it as `<name>.<file_type>` in the data directory (DATA_DIR, `/mnt/input` in a
    clinic's container; `./data` when you run the tool locally). `name` is the input's name in
    snake_case, `file_type` its type in lower case (`csv`, `tsv`, ...). If the project reads from
    an external database (TRE) instead, nothing is staged: connect to it yourself."""
    return Path(system_settings.data_dir) / f"\{name\}.\{file_type\}"


def model_dir() -> Path:
    """Where the ServerApp should save the final model, so FL-Net picks it up correctly.

    The engine starts Flower with MODEL_DIR set to this directory (and as the working
    directory), so always save here, never to a path of your own."""
    path = Path(system_settings.model_dir)
    path.mkdir(parents=True, exist_ok=True)
    return path
