import argparse
from pathlib import Path

from snapvault.capture import create_capture
from snapvault.processor import process
from snapvault.publish import publish


def main():
    parser = argparse.ArgumentParser(prog="snapvault")
    commands = parser.add_subparsers(dest="command", required=True)
    command = commands.add_parser("process")
    command.add_argument("--repo-root", type=Path, default=Path("."))
    command.add_argument("--dry-run", action="store_true")
    publishing = commands.add_parser("publish")
    publishing.add_argument("branch")
    creating = commands.add_parser("new", help="create a READY capture in the inbox")
    source = creating.add_mutually_exclusive_group(required=True)
    source.add_argument("--url")
    source.add_argument("--text")
    creating.add_argument("--title", help="stored as the capture's note")
    creating.add_argument("--repo-root", type=Path, default=Path("."))
    args = parser.parse_args()
    if args.command == "publish":
        return publish(args.branch)
    if args.command == "new":
        try:
            folder = create_capture(args.repo_root, args.url, args.text, args.title)
        except (OSError, ValueError) as exc:
            print(f"Could not create capture: {exc}")
            return 1
        print(folder)
        return 0
    return int(bool(process(args.repo_root, args.dry_run)))


if __name__ == "__main__":
    raise SystemExit(main())
