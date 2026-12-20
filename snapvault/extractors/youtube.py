from urllib.parse import urlsplit

from snapvault.models import Note

PRIORITY = 10


def matches(capture):
    return capture["kind"] == "url" and urlsplit(capture["url"]).hostname in {
        "youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be"
    }


def extract(capture, ctx):
    url = capture["url"]
    try:
        data = ctx.get("https://www.youtube.com/oembed", params={
            "url": url, "format": "json"
        }).json()
        title = data["title"]
        channel = data.get("author_name", "")
    except (OSError, ValueError, KeyError, TypeError, AttributeError):
        title, channel = url, ""
    body = f"Channel: {channel}\n\nTranscript unavailable." if channel else "Transcript unavailable."
    return Note(title, body, {"channel": channel})
