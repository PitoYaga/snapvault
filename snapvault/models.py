import ipaddress
import json
import socket
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any
from urllib.parse import urljoin, urlsplit

import requests

MAX_BYTES = 5_000_000
MAX_REDIRECTS = 5
TOTAL_TIMEOUT = 30.0
REDIRECT_CODES = {301, 302, 303, 307, 308}


class FetchError(OSError):
    """A network fetch was refused or failed."""


@dataclass
class Note:
    title: str
    body_markdown: str
    metadata: dict[str, Any] = field(default_factory=dict)
    attachments: list[str] = field(default_factory=list)


@dataclass
class Fetched:
    content: bytes
    charset: str = "utf-8"
    url: str = ""

    @property
    def text(self):
        try:
            return self.content.decode(self.charset or "utf-8", errors="replace")
        except LookupError:
            return self.content.decode("utf-8", errors="replace")

    def json(self):
        return json.loads(self.text)


def _blocked(address):
    if address.version == 6:
        if address.ipv4_mapped is not None:
            return _blocked(address.ipv4_mapped)
        if address.sixtofour is not None:
            return _blocked(address.sixtofour)
    return (
        address.is_private or address.is_loopback or address.is_link_local
        or address.is_multicast or address.is_reserved or address.is_unspecified
        or not address.is_global
    )


def check_public_url(url, resolver=None):
    """Reject non-HTTP(S) URLs and hosts that resolve to non-public addresses."""
    parts = urlsplit(url)
    host = parts.hostname
    if parts.scheme not in {"http", "https"} or not host:
        raise FetchError("Only HTTP(S) URLs with a host are allowed")
    if parts.username or parts.password:
        raise FetchError("URLs with credentials are not allowed")
    try:
        port = parts.port or (443 if parts.scheme == "https" else 80)
    except ValueError as exc:
        raise FetchError("Invalid URL port") from exc
    try:
        addresses = [ipaddress.ip_address(host.split("%")[0])]
    except ValueError:
        if resolver is None:
            return
        try:
            infos = resolver(host, port, type=socket.SOCK_STREAM)
        except OSError as exc:
            raise FetchError(f"Cannot resolve host: {host}") from exc
        addresses = [ipaddress.ip_address(info[4][0].split("%")[0]) for info in infos]
        if not addresses:
            raise FetchError(f"Cannot resolve host: {host}")
    for address in addresses:
        if _blocked(address):
            raise FetchError("Refusing to fetch a non-public address")


@dataclass
class Context:
    folder: Path
    http: Any = None
    resolver: Any = None
    max_bytes: int = MAX_BYTES
    max_redirects: int = MAX_REDIRECTS
    total_timeout: float = TOTAL_TIMEOUT
    clock: Any = time.monotonic

    def __post_init__(self):
        if self.http is None:
            # Real network access: ignore proxy variables and always resolve hosts
            # ourselves so every hop can be checked against public address rules.
            # A DNS answer could still change between this check and the connection.
            self.http = requests.Session()
            self.http.trust_env = False
            if self.resolver is None:
                self.resolver = socket.getaddrinfo

    def get(self, url, **kwargs):
        """Fetch a public URL with redirect, size and total time limits."""
        deadline = self.clock() + self.total_timeout
        params = kwargs.pop("params", None)
        for _ in range(self.max_redirects + 1):
            check_public_url(url, self.resolver)
            remaining = deadline - self.clock()
            if remaining <= 0:
                raise FetchError("Total time limit exceeded")
            response = self.http.get(
                url, params=params, timeout=(min(5, remaining), min(10, remaining)),
                stream=True, allow_redirects=False, **kwargs
            )
            try:
                headers = getattr(response, "headers", None) or {}
                if getattr(response, "status_code", 200) in REDIRECT_CODES:
                    location = headers.get("Location")
                    if not location:
                        raise FetchError("Redirect without a location")
                    url, params = urljoin(url, location), None
                    continue
                response.raise_for_status()
                return self._read(response, headers, url, deadline)
            finally:
                close = getattr(response, "close", None)
                if close:
                    close()
        raise FetchError("Too many redirects")

    def _read(self, response, headers, url, deadline):
        declared = headers.get("Content-Length")
        if declared and str(declared).isdigit() and int(declared) > self.max_bytes:
            raise FetchError("Response is too large")
        match = [part.strip()[8:] for part in headers.get("Content-Type", "").split(";")
                 if part.strip().lower().startswith("charset=")]
        charset = match[0].strip("\"'") if match else "utf-8"
        iterator = getattr(response, "iter_content", None)
        if iterator is None:
            content = response.text.encode("utf-8")
            if len(content) > self.max_bytes:
                raise FetchError("Response is too large")
            return Fetched(content, "utf-8", url)
        chunks, total = [], 0
        for chunk in iterator(chunk_size=8192):
            total += len(chunk)
            if total > self.max_bytes:
                raise FetchError("Response is too large")
            if self.clock() > deadline:
                raise FetchError("Total time limit exceeded")
            chunks.append(chunk)
        return Fetched(b"".join(chunks), charset, url)
