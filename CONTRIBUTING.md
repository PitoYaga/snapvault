# Contributing

Install the development dependencies with `pip install '.[dev]'` and run
`pytest -q` and `ruff check .`.

## Add an extractor

Create a single Python module in snapvault/extractors. The package discovers
modules automatically. Lower PRIORITY values run first (the generic fallback
extractors use 100). Use the injected context for HTTP requests.

```python
from urllib.parse import urlsplit

from snapvault.models import Note

PRIORITY = 20


def matches(capture):
    return (
        capture["kind"] == "url"
        and urlsplit(capture["url"]).hostname == "example.org"
    )


def extract(capture, ctx):
    url = capture["url"]
    try:
        data = ctx.get(url).json()
        return Note(data["title"], data["description"])
    except Exception:
        return Note(url, f"[Open source]({url})")
```

Return a Note with a title, Markdown body, optional metadata dictionary and
attachment names. The processor preserves manifest attachments for all
extractors. Add a representative anonymized fixture under tests/fixtures and
a test exercising matches, successful extraction and HTTP failure using a fake
HTTP client. Tests must run offline.

See [extractor ideas](docs/good-first-issues.md).
