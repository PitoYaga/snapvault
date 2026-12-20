"""Helpers that keep untrusted text safe in Markdown and YAML output."""

import html
import re
from typing import Any

import yaml

SAFE_SCHEMES = {"http", "https", "mailto", "tel"}

_CHARREF = re.compile(r"&(#[0-9]+|#[xX][0-9a-fA-F]+|[A-Za-z][A-Za-z0-9]*);")
_DESTINATION = re.compile(r"(\]\(\s*)(<[^>\n]*>|(?:[^\s()]|\([^\s()]*\))*)")
_REFERENCE = re.compile(r"(?m)^([ ]{0,3}\[[^\]\n]+\]:[ \t]*)(<[^>\n]*>|\S+)")


def escape_html(text: str) -> str:
    """Neutralize raw HTML and keep character references literal."""
    text = _CHARREF.sub(lambda match: "&amp;" + match.group(0)[1:], text)
    return text.replace("<", "&lt;")


def _clean_destination(match: re.Match) -> str:
    probe = html.unescape(match.group(2).strip("<>"))
    probe = re.sub(r"[\x00-\x20\x7f]+", "", probe).lower()
    scheme = re.match(r"([a-z][a-z0-9+.\-]*):", probe)
    if scheme and scheme.group(1) not in SAFE_SCHEMES:
        return match.group(1) + "#"
    return match.group(0)


def clean_links(text: str) -> str:
    """Replace link destinations that use scripting or data schemes."""
    text = _DESTINATION.sub(_clean_destination, text)
    return _REFERENCE.sub(_clean_destination, text)


def markdown(text: str) -> str:
    """Make untrusted Markdown safe to embed in a note."""
    return escape_html(clean_links(text))


def one_line(text: str) -> str:
    """Make untrusted text safe for a single-line context such as a heading."""
    return " ".join(markdown(text).split())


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
