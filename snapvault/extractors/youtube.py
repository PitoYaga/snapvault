from urllib.parse import urlsplit

from snapvault.models import Note
from snapvault.render import Paragraph, Text

PRIORITY = 10


def matches(capture):
    return capture["kind"] == "url" and urlsplit(capture["url"]).hostname in {
        "youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be"
    }


def extract(capture, ctx):
    url = capture["url"]
    title, channel = url, ""
    try:
        data = ctx.get("https://www.youtube.com/oembed", params={
            "url": url, "format": "json"
        }).json()
        if isinstance(data, dict) and isinstance(data.get("title"), str) and data["title"].strip():
            title = data["title"]
            author = data.get("author_name", "")
            channel = author if isinstance(author, str) else ""
    except (OSError, ValueError, KeyError, TypeError, AttributeError):
        pass
    body = f"Channel: {channel}\n\nTranscript unavailable." if channel else "Transcript unavailable."
    return Note(title, [Paragraph([Text(body)])], {"channel": channel})
