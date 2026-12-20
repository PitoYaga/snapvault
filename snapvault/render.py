"""Render typed content as CommonMark, with no raw Markdown escape hatch."""

import string
from dataclasses import dataclass
from urllib.parse import quote, urlsplit

BLOCK_LIMIT = 200_000
TOTAL_LIMIT = 2_000_000
TRUNCATED = "\n\n(Content truncated.)"


@dataclass
class Text:
    text: str


@dataclass
class Link:
    text: str
    url: str


@dataclass
class Image:
    url: str
    alt: str


@dataclass
class Emphasis:
    inlines: list


@dataclass
class Strong:
    inlines: list


@dataclass
class LineBreak:
    pass


@dataclass
class Paragraph:
    inlines: list


@dataclass
class Heading:
    level: int
    inlines: list


@dataclass
class ListBlock:
    items: list[list]
    ordered: bool = False


@dataclass
class Quote:
    blocks: list


@dataclass
class CodeBlock:
    text: str
    lang: str = ""


def escape_text(text):
    """Escape punctuation and indentation, and emit controlled line breaks."""
    lines = text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
    escaped = []
    for line in lines:
        trailing = len(line.rstrip(" "))
        prefix = len(line) - len(line.lstrip(" \t"))
        chars = []
        for index, char in enumerate(line):
            if char in "<>&":
                chars.append({"<": "&lt;", ">": "&gt;", "&": "&amp;"}[char])
            elif char in string.punctuation:
                chars.append("\\" + char)
            elif char == "\t" or (char == " " and (index < prefix or index >= trailing)):
                chars.append(f"&#{ord(char)};")
            elif ord(char) < 32 or ord(char) == 127:
                chars.append("\ufffd")
            else:
                chars.append(char)
        escaped.append("".join(chars))
    return "  \n".join(escaped)


def one_line(text):
    return escape_text(" ".join(text[:BLOCK_LIMIT].split()))


def safe_url(url):
    if not url or any(c.isspace() or ord(c) < 32 or ord(c) == 127 for c in url):
        return None
    if "\\" in url:
        return None
    try:
        parts = urlsplit(url)
        if parts.scheme in {"http", "https"}:
            if not parts.hostname or parts.username is not None or parts.password is not None:
                return None
            _ = parts.port
        elif parts.scheme != "mailto" or not parts.path or parts.netloc:
            return None
    except ValueError:
        return None
    return quote(url, safe=":/?#[]@!$&'()*+,;=%").replace("&", "&amp;")


def attachment_link(label, target, image=False):
    """Use a processor-generated, percent-encoded relative path."""
    return f"{'!' if image else ''}[{one_line(label)}](<{target}>)"


class Renderer:
    def __init__(self):
        self.remaining = TOTAL_LIMIT
        self.truncated = False

    def take(self, text):
        limit = min(self.remaining, BLOCK_LIMIT)
        if len(text) > limit:
            self.truncated = True
        encoded = text[:limit].encode("utf-8", errors="replace")
        if len(encoded) > limit:
            self.truncated = True
        result = encoded[:limit].decode("utf-8", errors="ignore")
        self.remaining -= min(len(encoded), limit)
        return result

    def inlines(self, nodes, depth):
        if depth > 32:
            self.truncated = True
            return ""
        parts = []
        for node in nodes:
            if self.remaining <= 0:
                self.truncated = True
                break
            self.remaining -= 1
            if isinstance(node, Text):
                parts.append(escape_text(self.take(node.text)))
            elif isinstance(node, (Link, Image)):
                label = one_line(self.take(node.text if isinstance(node, Link) else node.alt))
                url = self.take(node.url)
                destination = safe_url(url) if url == node.url else None
                prefix = "!" if isinstance(node, Image) else ""
                parts.append(f"{prefix}[{label}](<{destination}>)" if destination else label)
            elif isinstance(node, LineBreak):
                parts.append("  \n")
            elif isinstance(node, (Emphasis, Strong)):
                marker = "**" if isinstance(node, Strong) else "*"
                inner = self.inlines(node.inlines, depth + 1)
                parts.append(marker + inner + marker if inner else "")
            else:
                raise TypeError("Invalid inline content")
        return "".join(parts)

    def blocks(self, nodes, depth=0):
        if depth > 32:
            self.truncated = True
            return ""
        parts = []
        for node in nodes:
            if self.remaining <= 0:
                self.truncated = True
                break
            self.remaining -= 1
            if isinstance(node, (Paragraph, Heading)):
                available = self.remaining
                self.remaining = min(available, BLOCK_LIMIT)
                block_budget = self.remaining
                content = self.inlines(node.inlines, depth + 1)
                self.remaining = available - (block_budget - self.remaining)
                if isinstance(node, Heading):
                    content = "#" * min(6, max(1, node.level)) + " " + content.replace("\n", " ")
            elif isinstance(node, CodeBlock):
                code = self.take(node.text).replace("\r\n", "\n").replace("\r", "\n")
                longest = run = 0
                for char in code:
                    run = run + 1 if char == "`" else 0
                    longest = max(longest, run)
                fence = "`" * max(3, longest + 1)
                lang = self.take(node.lang)
                if not lang.isascii() or not all(c.isalnum() or c in "_+-" for c in lang):
                    lang = ""
                content = f"{fence}{lang}\n{code}\n{fence}"
            elif isinstance(node, Quote):
                content = "\n".join("> " + line for line in self.blocks(
                    node.blocks, depth + 1).split("\n"))
            elif isinstance(node, ListBlock):
                items = []
                for index, item in enumerate(node.items):
                    if self.remaining <= 0:
                        self.truncated = True
                        break
                    self.remaining -= 1
                    marker = f"{index + 1}. " if node.ordered else "- "
                    body = self.blocks(item, depth + 1)
                    items.append(marker + body.replace("\n", "\n" + " " * len(marker)))
                content = "\n".join(items)
            else:
                raise TypeError("Invalid block content")
            parts.append(content)
        return "\n\n".join(parts)


def render_blocks(blocks):
    renderer = Renderer()
    result = renderer.blocks(blocks)
    return result + (TRUNCATED if renderer.truncated else "")
