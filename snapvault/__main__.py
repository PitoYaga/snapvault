import argparse
from pathlib import Path

from snapvault.processor import output_paths, process
from snapvault.publish import publish


def main():
    parser = argparse.ArgumentParser(prog="snapvault")
    commands = parser.add_subparsers(dest="command", required=True)
    command = commands.add_parser("process")
    command.add_argument("--repo-root", type=Path, default=Path("."))
    command.add_argument("--dry-run", action="store_true")
    paths = commands.add_parser("paths", help="print repository paths a run may change")
    paths.add_argument("--repo-root", type=Path, default=Path("."))
    publishing = commands.add_parser("publish")
    publishing.add_argument("branch")
    args = parser.parse_args()
    if args.command == "publish":
        return publish(args.branch)
    if args.command == "paths":
        print("\n".join(output_paths(args.repo_root)))
        return 0
    return int(bool(process(args.repo_root, args.dry_run)))


if __name__ == "__main__":
    raise SystemExit(main())
