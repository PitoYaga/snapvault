"""Helpers that keep untrusted text safe in Markdown and YAML output."""

import html
import re
from typing import Any
from urllib.parse import quote

import yaml

SAFE_SCHEMES = {"http", "https", "mailto"}

_CHARREF = re.compile(r"&(#[0-9]+|#[xX][0-9a-fA-F]+|[A-Za-z][A-Za-z0-9]*);")
_DESTINATION = re.compile(r"(\]\(\s*)(<[^>\n]*>|(?:\\.|[^\s()]|\([^\s()]*\))*)")
_REFERENCE = re.compile(r"(?m)^([ ]{0,3}\[[^\]\n]+\]:\s*)(<[^>\n]*>|\S+)")
_CODE = re.compile(
    r"(?ms)^ {0,3}(`{3,}|~{3,})[^`\n]*\n.*?(?:^ {0,3}\1[`~]*[ \t]*(?:\n|$)|\Z)"
    r"|(?<![\\`])(`+)(?!`)(?:(?!\n[ \t]*\n).)*?(?<!`)\2(?!`)"
)
_ANGLE = re.compile(r"<(?:(?i:https?://|mailto:)[^\s<>]+|[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9.-]+)>"
                    r"|<")


def escape_html(text: str) -> str:
    """Neutralize raw HTML and keep character references literal."""
    text = _CHARREF.sub(lambda match: "&amp;" + match.group(0)[1:], text)
    return text.replace("<", "&lt;")


def _clean_destination(match: re.Match) -> str:
    probe = html.unescape(match.group(2).strip("<>"))
    probe = re.sub(r"\\([^\w\s])", r"\1", probe)
    probe = re.sub(r"[\x00-\x20\x7f]+", "", probe).lower()
    scheme = re.match(r"([a-z][a-z0-9+.\-]*):", probe)
    if scheme and scheme.group(1) not in SAFE_SCHEMES:
        return match.group(1) + "#"
    return match.group(0)


def clean_links(text: str) -> str:
    """Replace link destinations that use scripting or data schemes."""
    return _REFERENCE.sub(_clean_destination, _DESTINATION.sub(_clean_destination, text))


def _markdown_text(text):
    text = clean_links(text)
    # Preserve angle-bracket destinations while escaping raw HTML.
    destinations = re.compile(
        r"(?<!\\)(?:\[[^\]\n]*\]\(\s*|(?m:^[ ]{0,3}\[[^\]\n]+\]:\s*))"
        r"(<[^>\n]*>)(?=\s|\)|$)"
    )
    parts = []
    last = 0
    for match in destinations.finditer(text):
        parts.append(_escape_angles(text[last:match.start(1)]))
        angle = match.group(1)
        if re.match(r"<[A-Za-z][A-Za-z0-9-]*(?:[ \t]|/?>)", angle):
            # Use a percent-encoded relative destination to avoid a raw HTML tag.
            angle = quote(angle[1:-1], safe="/:@!$&'()*+,;=%?#")
        parts.append(angle)
        last = match.end(1)
    parts.append(_escape_angles(text[last:]))
    return "".join(parts)


def _escape_angles(text):
    return _ANGLE.sub(lambda match: "&lt;" if match.group() == "<" else match.group(), text)


def markdown(text: str) -> str:
    """Make untrusted Markdown safe to embed in a note."""
    parts = []
    last = 0
    for match in _CODE.finditer(text):
        parts.append(_markdown_text(text[last:match.start()]))
        parts.append(match.group())
        last = match.end()
    parts.append(_markdown_text(text[last:]))
    return "".join(parts)


def one_line(text: str) -> str:
    """Make untrusted text safe for a single-line context such as a heading."""
    return _markdown_text(" ".join(text.split()))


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
