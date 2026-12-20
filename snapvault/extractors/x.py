import re
from urllib.parse import urlsplit

from snapvault.models import Note
from snapvault.render import Link, Paragraph, Text

PRIORITY = 10


def matches(capture):
    return capture["kind"] == "url" and urlsplit(capture["url"]).hostname in {
        "x.com", "www.x.com", "twitter.com", "www.twitter.com", "mobile.twitter.com"
    }


def extract(capture, ctx):
    url = capture["url"]
    fallback = Note(url, [Paragraph([Link("Open post", url)])])
    match = re.search(r"/status/(\d+)", urlsplit(url).path)
    if not match:
        return fallback
    try:
        data = ctx.get(f"https://api.fxtwitter.com/status/{match[1]}").json()
        tweet = data["tweet"]
        author, text = tweet["author"], tweet["text"]
        name = author["name"]
        if not all(isinstance(value, str) for value in (name, text)) or not name.strip():
            return fallback
        screen_name = author.get("screen_name", "")
        return Note(f"Post by {name}", [Paragraph([Text(text)])], {
            "author": screen_name if isinstance(screen_name, str) else ""
        })
    except (OSError, ValueError, KeyError, TypeError, AttributeError):
        return fallback
