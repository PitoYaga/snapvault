import argparse
from pathlib import Path

from snapvault.processor import process


def main():
    parser = argparse.ArgumentParser(prog="snapvault")
    commands = parser.add_subparsers(dest="command", required=True)
    command = commands.add_parser("process")
    command.add_argument("--repo-root", type=Path, default=Path("."))
    command.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    return int(bool(process(args.repo_root, args.dry_run)))


if __name__ == "__main__":
    raise SystemExit(main())
