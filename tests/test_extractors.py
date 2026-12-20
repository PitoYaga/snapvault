import json
from pathlib import Path

import pytest

from snapvault.extractors import extract
from snapvault.models import Context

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
    assert body in note.body_markdown
    assert "hidden" not in note.body_markdown
    fallback, name = extract(capture, Context(tmp_path, HTTP()))
    assert name == source
    assert fallback.title == url
    assert url in fallback.body_markdown or "Transcript unavailable" in fallback.body_markdown


def test_text(tmp_path):
    note, source = extract({"kind": "text", "text": "Hello\nworld"}, Context(tmp_path, HTTP()))
    assert (source, note.title, note.body_markdown) == ("text", "Hello", "Hello\nworld")


def test_file(tmp_path):
    note, source = extract(
        {"kind": "file", "files": [{"name": "image.png"}]}, Context(tmp_path, HTTP())
    )
    assert source == "file"
    assert note.attachments == ["image.png"]
