"""Publish processing results on a dedicated Actions checkout."""

import os
import subprocess
from pathlib import Path

from snapvault.processor import log_text, process


def publish(branch):
    root = Path.cwd()

    def git(*args, check=False, **kwargs):
        kwargs.setdefault("stderr", subprocess.PIPE)
        result = subprocess.run(["git", *args], cwd=root, check=False, **kwargs)
        if result.stderr:
            print(f"Git: {log_text(os.fsdecode(result.stderr))}")
        if check:
            result.check_returncode()
        return result

    for attempt in range(3):
        changes = set()
        status = process(root, changes=changes)
        # Deleted untracked files have no pathspec in the index.
        paths = []
        for path in sorted(changes):
            relative = str(path.relative_to(root))
            literal = ":(literal)" + relative
            if os.path.lexists(path) or git(
                "ls-files", "--error-unmatch", "--", literal,
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            ).returncode == 0:
                paths.append(os.fsencode(literal) + b"\0")
        if paths:
            try:
                git("add", "--pathspec-from-file=-", "--pathspec-file-nul",
                    input=b"".join(paths), check=True)
            except subprocess.CalledProcessError:
                print("ERROR: Could not stage processing results; check ignored paths and git errors")
                return 1
        if git("diff", "--cached", "--quiet").returncode == 1:
            git("commit", "-m", "Process captures", check=True)
        if git("push", "origin", f"HEAD:refs/heads/{branch}").returncode == 0:
            return int(bool(status))
        if attempt < 2:
            try:
                git("fetch", "origin", branch, check=True)
                git("reset", "--hard", "FETCH_HEAD", check=True)
            except subprocess.CalledProcessError:
                print("ERROR: Could not refresh the checkout for publication retry")
                return 1
    print("Could not publish results after 3 attempts")
    return 1
