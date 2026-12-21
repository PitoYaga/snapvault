from types import SimpleNamespace

from snapvault import publish


def test_retry_processes_and_pushes_three_times(tmp_path, monkeypatch, capsys):
    monkeypatch.chdir(tmp_path)
    changes = tmp_path / "notes/[literal].md"
    changes.parent.mkdir()
    calls = []
    runs = []

    def process(root, changes=None):
        runs.append(root)
        changes.add(root / "notes/[literal].md")
        (root / "notes/[literal].md").write_text("note")
        return 1

    def git(args, **kwargs):
        calls.append((args, kwargs))
        command = args[1]
        code = int(command == "diff" or (command == "push" and len(runs) < 3))
        return SimpleNamespace(returncode=code, stderr=b"error\n::warning::injected",
                               check_returncode=lambda: None)

    monkeypatch.setattr(publish, "process", process)
    monkeypatch.setattr(publish.subprocess, "run", git)
    assert publish.publish("main") == 1
    output = capsys.readouterr().out
    assert r"Git: error\x0a::warning::injected" in output
    assert "\n::warning::injected" not in output
    assert len(runs) == 3
    assert sum(args[1] == "commit" for args, _ in calls) == 3
    assert sum(args[1] == "push" for args, _ in calls) == 3
    assert calls[-1][0][1] == "push"
    for args, kwargs in calls:
        if args[1] == "add":
            assert kwargs["input"] == b":(literal)notes/[literal].md\0"


def test_real_git_publish(tmp_path, monkeypatch):
    import subprocess
    from pathlib import Path

    from test_processor import capture

    local = tmp_path / "local"
    local.mkdir()
    remote = tmp_path / "remote.git"
    monkeypatch.chdir(local)

    def git(*args):
        return subprocess.check_output(["git", *args], text=True).strip()

    git("init", "--bare", str(remote))
    git("init", "-b", "main")
    git("config", "user.name", "Test")
    git("config", "user.email", "test@example.org")
    (local / "templates").mkdir()
    (local / "templates/default.md").write_text(
        (Path(__file__).resolve().parents[1] / "templates/default.md").read_text()
    )
    folder = capture(local, attachment=True, names=("[literal].png",))
    git("add", ".")
    git("commit", "-m", "Initial capture")
    git("remote", "add", "origin", str(remote))
    git("push", "origin", "main")
    other = tmp_path / "other"
    git("clone", "--branch", "main", str(remote), str(other))
    git("-C", str(other), "config", "user.name", "Test")
    git("-C", str(other), "config", "user.email", "test@example.org")
    (other / "remote-change.txt").write_text("remote change")
    git("-C", str(other), "add", "remote-change.txt")
    git("-C", str(other), "commit", "-m", "Concurrent change")
    git("-C", str(other), "push", "origin", "main")
    (local / "unrelated.txt").write_text("untracked")
    assert publish.publish("main") == 0
    files = git("--git-dir", str(remote), "ls-tree", "-r", "--name-only", "main").splitlines()
    assert "notes/2026-01-01-literal-png.md" in files
    assert "notes/attachments/a1b2c3d4/[literal].png" in files
    assert not any(path.startswith("inbox/") for path in files)
    assert "unrelated.txt" not in files
    assert "remote-change.txt" in files
    assert not folder.exists()
    assert publish.publish("main") == 0


    # A generated note ignored by Git must yield an actionable failure.
    (local / ".gitignore").write_text("notes/2026-01-01-hello-world.md\n")
    capture(local, ident="b1b2c3d4")
    assert publish.publish("main") == 1
    assert "notes/2026-01-01-hello-world.md" not in git(
        "--git-dir", str(remote), "ls-tree", "-r", "--name-only", "main"
    ).splitlines()
