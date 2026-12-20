import json
from pathlib import Path

import pytest

from snapvault.extractors import extract
from snapvault.models import Context
from snapvault.render import render_blocks

FIXTURES = Path(__file__).parent / "fixtures"


class Response:
    def __init__(self, text):
        self.text = text

    def raise_for_status(self):
        pass

    def json(self):
        return json.loads(self.text)


class HTTP:
    def __init__(self, fixture=None):
        self.fixture = fixture

    def get(self, url, **kwargs):
        if self.fixture is None:
            raise OSError("offline")
        return Response((FIXTURES / self.fixture).read_text())


@pytest.mark.parametrize("url,fixture,source,title,body", [
    ("https://youtu.be/example", "youtube.json", "youtube", "Sample video", "Sample channel"),
    ("https://x.com/example/status/123", "x.json", "x", "Post by Example author", "Sample post"),
    ("https://example.org/story", "article.html", "article", "Sample article", "Readable paragraph"),
])
def test_remote_extractors(tmp_path, url, fixture, source, title, body):
    capture = {"kind": "url", "url": url}
    note, name = extract(capture, Context(tmp_path, HTTP(fixture)))
    assert name == source
    assert note.title == title
    assert body in render_blocks(note.blocks)
    assert "hidden" not in render_blocks(note.blocks)
    fallback, name = extract(capture, Context(tmp_path, HTTP()))
    assert name == source
    assert fallback.title == url
    assert url in render_blocks(fallback.blocks) or "Transcript unavailable" in render_blocks(fallback.blocks)


def test_text(tmp_path):
    note, source = extract({"kind": "text", "text": "Hello\nworld"}, Context(tmp_path, HTTP()))
    assert (source, note.title, render_blocks(note.blocks)) == ("text", "Hello", "Hello  \nworld")


def test_file(tmp_path):
    note, source = extract(
        {"kind": "file", "files": [{"name": "image.png"}]}, Context(tmp_path, HTTP())
    )
    assert source == "file"
    assert note.attachments == ["image.png"]


def test_article_structure(tmp_path):
    html = (
        '<main><h2>Heading</h2><p>Before <strong>bold</strong> '
        '<a href="/story">story</a> <a href="javascript:x">bad</a></p>'
        '<ul><li>One</li><li>Two</li></ul><blockquote>Quote</blockquote>'
        '<pre>if x &lt; y:\n    print(`x`)</pre>'
        '<img src="/image.png" alt="picture"></main>'
    )

    class ArticleHTTP:
        def get(self, url, **kwargs):
            return Response(html)

    note, _ = extract({"kind": "url", "url": "https://example.org/"}, Context(tmp_path, ArticleHTTP()))
    body = render_blocks(note.blocks)
    assert "## Heading" in body
    assert "**bold**" in body
    assert "[story](<https://example.org/story>)" in body
    assert "javascript:" not in body and "bad" in body
    assert "- One\n- Two" in body and "> Quote" in body
    assert "```\nif x < y:\n    print(`x`)\n```" in body
    assert "![picture](<https://example.org/image.png>)" in body
