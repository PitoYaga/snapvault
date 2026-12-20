from types import SimpleNamespace

from snapvault import publish


def test_retry_processes_and_pushes_three_times(tmp_path, monkeypatch):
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
        return SimpleNamespace(returncode=code)

    monkeypatch.setattr(publish, "process", process)
    monkeypatch.setattr(publish.subprocess, "run", git)
    assert publish.publish("main") == 1
    assert len(runs) == 3
    assert sum(args[1] == "commit" for args, _ in calls) == 3
    assert sum(args[1] == "push" for args, _ in calls) == 3
    assert calls[-1][0][1] == "push"
    for args, kwargs in calls:
        if args[1] == "add":
            assert kwargs["input"] == b":(literal)notes/[literal].md\0"
