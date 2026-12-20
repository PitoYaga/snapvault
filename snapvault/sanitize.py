"""Single-line YAML serialization helpers."""

from typing import Any

import yaml


def _plain_ok(char: str) -> bool:
    if char in "\u2028\u2029\ufeff":
        return False
    return "\x20" <= char <= "\x7e" or ("\xa0" <= char and char.isprintable())


class _Dumper(yaml.SafeDumper):
    pass


def _represent_str(dumper: yaml.SafeDumper, data: str) -> yaml.ScalarNode:
    style = None if all(_plain_ok(char) for char in data) else '"'
    return dumper.represent_scalar("tag:yaml.org,2002:str", data, style=style)


_Dumper.add_representer(str, _represent_str)


def _plain(value: Any) -> Any:
    if isinstance(value, dict):
        return {str(key): _plain(item) for key, item in value.items()}
    if isinstance(value, (list, tuple)):
        return [_plain(item) for item in value]
    if value is None or isinstance(value, (str, bool, int, float)):
        return value
    return str(value)


def yaml_value(value: Any) -> str:
    """Serialize a value as a single-line YAML flow node."""
    text = yaml.dump(
        _plain(value), Dumper=_Dumper, default_flow_style=True, allow_unicode=True,
        width=2**30,
    ).rstrip("\n")
    return text.removesuffix("\n...")
