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
from snapvault.render import Link, Paragraph, Text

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
        title, description = data["title"], data["description"]
        if not isinstance(title, str) or not isinstance(description, str):
            raise ValueError("unexpected field types")
        return Note(title, [Paragraph([Text(description)])])
    except (OSError, ValueError, KeyError, TypeError):
        # Expected network and data problems only: let real bugs surface.
        return Note(url, [Paragraph([Link("Open source", url)])])
```

`ctx.get` only fetches public HTTP(S) hosts, follows at most five redirects and
stops after 5 MB or 30 seconds. Violations raise an `OSError` subclass, so the
fallback above handles them. Never trust API field types: check them before
building a Note. Use typed blocks and inline nodes from snapvault.render.
Text holds literal user or API text, and Link holds a label and a URL.
The renderer escapes text and validates destinations. Raw Markdown strings
are rejected as note bodies.

Return a Note with a title, list of blocks, optional metadata dictionary and
attachment names. The processor preserves manifest attachments for all
extractors. Add a representative anonymized fixture under tests/fixtures and
a test exercising matches, successful extraction and HTTP failure using a fake
HTTP client. Tests must run offline.

See [extractor ideas](docs/good-first-issues.md).
