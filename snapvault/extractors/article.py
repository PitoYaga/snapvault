from dataclasses import dataclass, field
from html.parser import HTMLParser
from urllib.parse import urljoin

from snapvault.models import Note
from snapvault.render import (
    CodeBlock,
    Emphasis,
    Heading,
    Image,
    LineBreak,
    Link,
    ListBlock,
    Paragraph,
    Quote,
    Strong,
    Text,
)

PRIORITY = 100
HIDDEN = {"script", "style", "nav", "footer", "header", "aside", "noscript", "head"}
VOID = {"area", "base", "br", "col", "embed", "hr", "img", "input",
        "link", "meta", "param", "source", "track", "wbr"}
CONTAINERS = {"div", "section", "article", "main", "body", "html", "li"}
HEADINGS = {"h1", "h2", "h3", "h4", "h5", "h6"}


@dataclass
class Element:
    tag: str
    attrs: dict = field(default_factory=dict)
    children: list = field(default_factory=list)


class ArticleParser(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.root = Element("root")
        self.stack = [self.root]
        self.title = None
        self.main = None
        self.overflow = 0

    def handle_starttag(self, tag, attrs):
        if self.overflow or len(self.stack) >= 32:
            if tag not in VOID:
                self.overflow += 1
            return
        node = Element(tag, dict(attrs))
        self.stack[-1].children.append(node)
        if tag == "title":
            self.title = node
        if tag in {"article", "main"} and self.main is None:
            self.main = node
        if tag not in VOID:
            self.stack.append(node)

    def handle_endtag(self, tag):
        if self.overflow:
            self.overflow -= 1
            return
        for index in range(len(self.stack) - 1, 0, -1):
            if self.stack[index].tag == tag:
                del self.stack[index:]
                break

    def handle_data(self, data):
        if not self.overflow:
            self.stack[-1].children.append(data)


def plain(node):
    if isinstance(node, str):
        return node
    return "".join(plain(child) for child in node.children)


def inline(node, url):
    if isinstance(node, str):
        normalized = " ".join(node.split())
        if node[:1].isspace():
            normalized = " " + normalized
        if node[-1:].isspace() and node.strip():
            normalized += " "
        return [Text(normalized)]
    if node.tag in HIDDEN:
        return []
    if node.tag == "br":
        return [LineBreak()]
    if node.tag == "a":
        return [Link(plain(node), urljoin(url, node.attrs.get("href") or ""))]
    if node.tag == "img":
        return [Image(urljoin(url, node.attrs.get("src") or ""), node.attrs.get("alt") or "")]
    children = [item for child in node.children for item in inline(child, url)]
    if node.tag in {"em", "i"}:
        return [Emphasis(children)]
    if node.tag in {"strong", "b"}:
        return [Strong(children)]
    return children


def blocks(nodes, url):
    result, pending = [], []

    def flush():
        if pending and any(not isinstance(item, Text) or item.text.strip() for item in pending):
            result.append(Paragraph(pending[:]))
        pending.clear()

    for node in nodes:
        if isinstance(node, str):
            pending.extend(inline(node, url))
            continue
        tag = node.tag
        if tag in HIDDEN:
            continue
        if tag in CONTAINERS | HEADINGS | {"p", "pre", "blockquote", "ul", "ol"}:
            flush()
            if tag in HEADINGS:
                result.append(Heading(int(tag[1]), inline(node, url)))
            elif tag == "pre":
                result.append(CodeBlock(plain(node)))
            elif tag == "blockquote":
                result.append(Quote(blocks(node.children, url)))
            elif tag in {"ul", "ol"}:
                result.append(ListBlock([
                    blocks(child.children, url) for child in node.children
                    if isinstance(child, Element) and child.tag == "li"
                ], ordered=tag == "ol"))
            else:
                result.extend(blocks(node.children, url))
        else:
            pending.extend(inline(node, url))
    flush()
    return result


def matches(capture):
    return capture["kind"] == "url"


def extract(capture, ctx):
    url = capture["url"]
    fallback = [Paragraph([Link("Open article", url)])]
    try:
        parser = ArticleParser()
        fetched = ctx.get(url)
        parser.feed(fetched.text)
        parser.close()
        body = blocks((parser.main or parser.root).children, fetched.url or url)
        title = plain(parser.title).strip() if parser.title else ""
        return Note(title or url, body or fallback)
    except (OSError, ValueError, KeyError, TypeError, AttributeError):
        return Note(url, fallback)
