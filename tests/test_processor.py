import hashlib
import json
import shutil
from pathlib import Path

import pytest
import yaml

from snapvault.processor import process

ROOT = Path(__file__).resolve().parents[1]


@pytest.fixture
def repo(tmp_path):
    shutil.copytree(ROOT / "templates", tmp_path / "templates")
    return tmp_path


def capture(repo, ready=True, attachment=False, timestamp="20260101T123000Z"):
    folder = repo / "inbox" / f"{timestamp}-a1b2c3d4"
    folder.mkdir(parents=True)
    manifest = {
        "schema_version": 1,
        "id": "a1b2c3d4",
        "created_at": "2026-01-01T12:30:00Z",
        "client": {"name": "Test", "version": "1", "platform": "android"},
        "kind": "text",
        "text": "Hello: world",
        "note": "Remember this",
        "files": [],
    }
    if attachment:
        data = b"image bytes"
        (folder / "image.png").write_bytes(data)
        manifest["kind"] = "file"
        manifest["files"] = [{
            "name": "image.png", "mime": "image/png", "size": len(data),
            "sha256": hashlib.sha256(data).hexdigest(),
        }]
    (folder / "capture.json").write_text(json.dumps(manifest))
    if ready:
        (folder / "READY").touch()
    return folder


def test_ready_dry_run_idempotency(repo):
    folder = capture(repo, ready=False)
    assert process(repo) == 0
    assert not (repo / "notes").exists()
    (folder / "READY").touch()
    assert process(repo, dry_run=True) == 0
    assert folder.exists()
    assert not (repo / "notes").exists()
    assert process(repo) == 0
    target = repo / "notes/a1b2c3d4.md"
    original = target.read_text()
    assert not folder.exists()
    assert "Hello: world" in original
    capture(repo)
    assert process(repo) == 0
    assert target.read_text() == original
    assert not folder.exists()


def test_size_error_and_retry(repo):
    folder = capture(repo, attachment=True)
    config = repo / "snapvault.yml"
    config.write_text("max_file_mb: 0.000001\n")
    assert process(repo) == 1
    assert "size limit" in (folder / "ERROR.md").read_text()
    assert not (repo / "notes").exists()
    config.write_text("after_process: move\n")
    assert process(repo) == 0
    assert (repo / "processed" / folder.name / "READY").exists()
    assert (repo / "notes/attachments/a1b2c3d4/image.png").read_bytes() == b"image bytes"


def test_obsidian_template(repo):
    capture(repo, attachment=True)
    (repo / "snapvault.yml").write_text("template: templates/examples/obsidian-inbox-card.md\n")
    assert process(repo) == 0
    note = (repo / "notes/a1b2c3d4.md").read_text()
    metadata = yaml.safe_load(note.split("---", 2)[1])
    assert metadata == {
        "tur": "yakala", "durum": "bekliyor", "kaynak_turu": "file",
        "baslik": "image.png", "yakalandi": "2026-01-01T12:30:00Z",
        "arac": "android", "ek_urller": ["attachments/a1b2c3d4/image.png"],
    }
    assert "## Neden" in note and "Remember this" in note
    assert "## Dosyalar" in note and "![image.png]" in note


def test_default_template_with_yaml_special_characters(repo):
    capture(repo)
    assert process(repo) == 0
    note = (repo / "notes/a1b2c3d4.md").read_text()
    metadata = yaml.safe_load(note.split("---", 2)[1])
    assert metadata["title"] == "Hello: world"
    assert metadata["source_type"] == "text"
    assert "# Hello: world" in note


def test_invalid_checksum(repo):
    folder = capture(repo, attachment=True)
    (folder / "image.png").write_bytes(b"other bytes")
    assert process(repo) == 1
    assert "checksum mismatch" in (folder / "ERROR.md").read_text()
    assert not (repo / "notes").exists()
