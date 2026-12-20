import hashlib
import json
import os
import re
import shutil
from datetime import datetime
from pathlib import Path
from urllib.parse import quote, urlsplit

import yaml

from snapvault.extractors import extract
from snapvault.models import Context

DEFAULTS = {
    "notes_dir": "notes",
    "attachments_dir": "notes/attachments",
    "template": "templates/default.md",
    "filename_pattern": "{id}.md",
    "after_process": "delete",
    "max_file_mb": 25,
}


def inside(root, path):
    result = (root / path).resolve()
    if not result.is_relative_to(root) or result == root:
        raise ValueError(f"Path must stay inside {root.name}")
    return result


def validate(folder, maximum):
    manifest = folder / "capture.json"
    ready = folder / "READY"
    if manifest.is_symlink() or ready.is_symlink() or ready.stat().st_size:
        raise ValueError("Expected a regular manifest and empty READY file")
    capture = json.loads(manifest.read_text(encoding="utf-8"))
    if type(capture["schema_version"]) is not int or capture["schema_version"] != 1:
        raise ValueError("Unsupported schema version")
    identifier = capture["id"]
    if not re.fullmatch(r"[0-9a-f]{8}", identifier):
        raise ValueError("Invalid capture id")
    created = capture["created_at"]
    if not re.fullmatch(r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ", created):
        raise ValueError("created_at must be UTC ISO8601")
    timestamp = datetime.fromisoformat(created)
    if folder.name != timestamp.strftime("%Y%m%dT%H%M%SZ") + "-" + identifier:
        raise ValueError("Folder name does not match capture")
    for key in ("name", "version", "platform"):
        if not isinstance(capture["client"][key], str) or not capture["client"][key]:
            raise ValueError(f"Invalid client {key}")
    for key in ("url", "text", "note", "source_app"):
        if key in capture and not isinstance(capture[key], str):
            raise ValueError(f"Invalid {key}")
    kind = capture["kind"]
    if kind not in {"url", "text", "file"}:
        raise ValueError("Invalid kind")
    if kind == "url" or "url" in capture:
        parsed = urlsplit(capture["url"])
        if parsed.scheme not in {"http", "https"} or not parsed.hostname:
            raise ValueError("Expected HTTP(S) URL")
    if kind == "text" and "text" not in capture:
        raise ValueError("Missing text")
    files = capture["files"]
    if not isinstance(files, list) or (kind == "file" and not files):
        raise ValueError("Invalid files list")
    seen = set()
    for item in files:
        name = item["name"]
        if (not name or name in {".", "..", "capture.json", "READY", "ERROR.md"}
                or "/" in name or "\\" in name or name in seen):
            raise ValueError("Invalid or duplicate attachment name")
        seen.add(name)
        path = folder / name
        if path.is_symlink() or not path.is_file():
            raise ValueError(f"Missing attachment: {name}")
        size = path.stat().st_size
        if size > maximum:
            raise ValueError(f"Attachment exceeds size limit: {name}")
        if type(item["size"]) is not int or size != item["size"]:
            raise ValueError(f"Attachment size mismatch: {name}")
        with path.open("rb") as stream:
            digest = hashlib.file_digest(stream, "sha256").hexdigest()
        if digest != item["sha256"]:
            raise ValueError(f"Attachment checksum mismatch: {name}")
        if not isinstance(item["mime"], str) or not item["mime"]:
            raise ValueError("Invalid attachment MIME type")
    return capture


def yaml_value(value):
    return json.dumps(value, ensure_ascii=False)


def render(template, capture, note, source, links):
    fields = {
        "id": capture["id"],
        "title": note.title,
        "created_at": capture["created_at"],
        "source_type": source,
        "platform": capture["client"]["platform"],
        "url": capture.get("url", ""),
        "user_note": capture.get("note", ""),
        "body": note.body_markdown,
        "attachment_urls": [url for _, url in links],
        "attachments": "\n".join(markdown for markdown, _ in links),
        "metadata": note.metadata,
    }
    fields["source_section"] = f"## Source\n\n{fields['url']}" if fields["url"] else ""
    fields["files_section"] = f"## Files\n\n{fields['attachments']}" if links else ""
    fields["obsidian_source_section"] = (
        f"## Kaynak\n\n{fields['url']}" if fields["url"] else ""
    )
    fields["obsidian_files_section"] = (
        f"## Dosyalar\n\n{fields['attachments']}" if links else ""
    )
    fields["obsidian_url_field"] = f"url: {yaml_value(fields['url'])}\n" if fields["url"] else ""
    fields["obsidian_attachments_field"] = (
        f"ek_urller: {yaml_value(fields['attachment_urls'])}\n" if links else ""
    )

    def replace(match):
        name = match[1]
        if name.endswith("_yaml"):
            return yaml_value(fields[name[:-5]])
        return str(fields[name])

    return re.sub(r"\{\{(\w+)\}\}", replace, template)


def atomic_write(path, content):
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_name(path.name + ".snapvault-tmp")
    temporary.write_text(content, encoding="utf-8")
    temporary.replace(path)


def cleanup(root, folder, mode):
    if mode == "move":
        destination = inside(root, Path("processed") / folder.name)
        destination.parent.mkdir(parents=True, exist_ok=True)
        if destination.exists():
            raise ValueError("Processed folder already exists")
        error = folder / "ERROR.md"
        error.unlink(missing_ok=True)
        folder.rename(destination)
    else:
        shutil.rmtree(folder)


def process(root, dry_run=False, http=None):
    root = Path(root).resolve()
    config = DEFAULTS.copy()
    config_path = root / "snapvault.yml"
    if config_path.exists():
        config.update(yaml.safe_load(config_path.read_text(encoding="utf-8")) or {})
    if config["after_process"] not in {"delete", "move"}:
        raise ValueError("Invalid after_process")
    maximum = float(config["max_file_mb"]) * 1_000_000
    if not 0 < maximum < float("inf"):
        raise ValueError("Invalid max_file_mb")
    template = inside(root, config["template"]).read_text(encoding="utf-8")
    notes = inside(root, config["notes_dir"])
    attachments = inside(root, config["attachments_dir"])
    inbox = root / "inbox"
    if not inbox.exists():
        return 0
    failures = 0
    for folder in sorted(inbox.iterdir()):
        if folder.is_symlink() or not folder.is_dir() or not (folder / "READY").is_file():
            continue
        try:
            capture = validate(folder, maximum)
            identifier = capture["id"]
            marker = inside(root, Path(".snapvault/processed") / f"{identifier}.json")
            if marker.exists():
                if not dry_run:
                    cleanup(root, folder, config["after_process"])
                continue
            ctx = Context(folder) if http is None else Context(folder, http)
            note, source = extract(capture, ctx)
            slug = re.sub(r"[^\w-]+", "-", note.title).strip("-")[:80] or "capture"
            filename = config["filename_pattern"].format(
                id=identifier, title=slug, date=capture["created_at"][:10],
                source_type=source
            )
            target = inside(notes, filename)
            if target.suffix != ".md":
                raise ValueError("filename_pattern must produce a Markdown file")
            # Reserve a stable output path before writing any generated files.
            pending = marker.with_suffix(".pending")
            if pending.exists():
                target = inside(root, json.loads(pending.read_text())["note"])
            elif target.exists() or any(
                json.loads(record.read_text())["note"] == str(target.relative_to(root))
                for record in marker.parent.glob("*.pending")
            ):
                raise ValueError("Note filename already exists or is reserved")
            links = []
            for item in capture["files"]:
                name = item["name"]
                destination = inside(attachments, Path(identifier) / name)
                url = quote(os.path.relpath(destination, target.parent), safe="/")
                prefix = "!" if item["mime"].startswith("image/") else ""
                label = name.replace("[", "\\[").replace("]", "\\]")
                links.append((f"{prefix}[{label}]({url})", url))
            output = render(template, capture, note, source, links)
            if dry_run:
                print(f"Would process {folder.name} -> {target.relative_to(root)}")
                continue
            reservation = json.dumps({"note": str(target.relative_to(root))})
            atomic_write(pending, reservation)
            for item in capture["files"]:
                destination = inside(attachments, Path(identifier) / item["name"])
                destination.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(folder / item["name"], destination)
            atomic_write(target, output)
            pending.replace(marker)
            cleanup(root, folder, config["after_process"])
            print(f"Processed {folder.name}")
        except Exception as exc:  # noqa: BLE001 - isolate failures per capture
            failures += 1
            print(f"Failed {folder.name}: {exc}")
            if not dry_run:
                atomic_write(folder / "ERROR.md", f"# Processing failed\n\n{exc}\n")
    return failures
