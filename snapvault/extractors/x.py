import re
from urllib.parse import urlsplit

from snapvault.models import Note

PRIORITY = 10


def matches(capture):
    return capture["kind"] == "url" and urlsplit(capture["url"]).hostname in {
        "x.com", "www.x.com", "twitter.com", "www.twitter.com", "mobile.twitter.com"
    }


def extract(capture, ctx):
    url = capture["url"]
    match = re.search(r"/status/(\d+)", urlsplit(url).path)
    if match:
        try:
            tweet = ctx.get(f"https://api.fxtwitter.com/status/{match[1]}").json()["tweet"]
            author = tweet["author"]
            return Note(f"Post by {author['name']}", tweet["text"], {
                "author": author.get("screen_name", "")
            })
        except (OSError, ValueError, KeyError, TypeError, AttributeError):
            return Note(url, f"[Open post]({url})")
    return Note(url, f"[Open post]({url})")
