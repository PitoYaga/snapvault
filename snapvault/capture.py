import json
import platform
import secrets
import shutil
from datetime import UTC, datetime
from importlib.metadata import PackageNotFoundError, version
from pathlib import Path

from snapvault.processor import DEFAULTS, atomic_write, make_dirs, parse_limit, validate


def client_info():
    try:
        release = version("snapvault")
    except PackageNotFoundError:
        release = "dev"
    return {"name": "snapvault-cli", "version": release,
            "platform": platform.system().lower() or "cli"}


def new_identifier(root):
    inbox, processed = root / "inbox", root / ".snapvault" / "processed"
    while True:
        identifier = secrets.token_hex(4)
        if not (processed / f"{identifier}.json").exists() and not any(
            inbox.glob(f"*-{identifier}")
        ):
            return identifier


def create_capture(root, url=None, text=None, title=None, now=None):
    """Write a READY capture into root/inbox and return its folder.

    The manifest is checked with the processor's own validate() before the
    capture is left in the inbox, so the CLI cannot produce an invalid one.
    """
    if (url is None) == (text is None):
        raise ValueError("Give exactly one of --url or --text")
    root = Path(root).resolve()
    if not root.is_dir():
        raise ValueError(f"Invalid --repo-root: directory does not exist: {root}")
    now = (now or datetime.now(UTC)).replace(microsecond=0)
    identifier = new_identifier(root)
    manifest = {
        "schema_version": 1,
        "id": identifier,
        "created_at": now.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "client": client_info(),
        "kind": "url" if url is not None else "text",
        "files": [],
    }
    manifest["url" if url is not None else "text"] = url if url is not None else text
    if title:
        manifest["note"] = title
    folder = root / "inbox" / f"{now.strftime('%Y%m%dT%H%M%SZ')}-{identifier}"
    make_dirs(root, folder)
    try:
        atomic_write(folder / "capture.json", json.dumps(manifest, indent=2) + "\n", root)
        atomic_write(folder / "READY", "", root, exclusive=True)
        validate(folder, parse_limit(DEFAULTS["max_file_mb"]))
    except BaseException:
        shutil.rmtree(folder, ignore_errors=True)
        raise
    return folder
