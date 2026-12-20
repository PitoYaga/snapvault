# Security model

Snapvault processes captures written to the owner's repository using the
owner's token. The GitHub Action runs a single process on a short-lived,
isolated runner. Repository configuration, templates, workflow code, and
the repository owner are trusted. A concurrent local attacker is outside
this deployment model.

Shared URLs and fetched page content are untrusted. Malformed or outdated
clients may create invalid captures, and processing may be interrupted.

## Controls

- HTTP(S) fetches check every redirect and all resolved addresses against
  public-address rules, including embedded IPv4 addresses. Requests connect
  to a checked numeric address with the original Host and TLS server name.
  Proxy environment variables are ignored. TLS verification stays enabled.
  DNS rebinding is a lower risk in this setting; pinning removes the second
  hostname lookup for the connection.
- Redirect bodies are closed unread. A bounded worker limits elapsed fetch
  time, including DNS, and socket timeouts and response byte limits also
  apply. A timed-out daemon worker may finish later if a system DNS lookup
  or socket read cannot be interrupted immediately.
- Markdown output escapes raw HTML and checks link schemes. Code spans,
  fenced code, entities and ordinary autolinks are supported by a small
  tokenizer. Markdown renderer extensions may have different parsing rules;
  use a renderer with its own HTML and URL sanitization for untrusted notes.
- Capture validation checks paths, file types, sizes and checksums. Pending
  records track output paths and digests; existing attachments without
  recorded ownership are rejected. Legacy pending records can recover
  a matching note, but existing attachments require manual resolution.
- File reads use directory descriptors and reject symbolic links throughout
  the path. Atomic writes use unique temporary files and check parent
  components. Directory creation, renames and recursive cleanup still use
  pathname operations, so a concurrent local attacker could race those
  checks (TOCTOU). This lower-risk scenario is outside the isolated
  single-process runner assumption; full directory-descriptor conversion
  would add substantial complexity to the transaction and cleanup code.
- The publication workflow stages literal file paths recorded by processing.
  It retries rejected pushes on the latest fetched branch, at most three
  times, on its dedicated checkout.
