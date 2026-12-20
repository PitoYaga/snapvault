from snapvault.models import Note
from snapvault.render import Paragraph, Text

PRIORITY = 100


def matches(capture):
    return capture["kind"] == "text"


def extract(capture, ctx):
    body = capture.get("text", "")
    title = (body or capture.get("note") or "Text capture").strip().splitlines()
    return Note(title[0][:100] if title else "Text capture", [Paragraph([Text(body)])])
