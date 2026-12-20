from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

import requests


@dataclass
class Note:
    title: str
    body_markdown: str
    metadata: dict[str, Any] = field(default_factory=dict)
    attachments: list[str] = field(default_factory=list)


@dataclass
class Context:
    folder: Path
    http: Any = field(default_factory=requests.Session)

    def get(self, url, **kwargs):
        response = self.http.get(url, timeout=15, **kwargs)
        response.raise_for_status()
        return response
