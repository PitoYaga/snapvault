# snapvault

Save shared links, text and files to your own GitHub repository as Markdown
notes. GitHub Actions runs the extractor on ready captures. No server required.

## Setup

1. Select **Use this template** on GitHub to create your own repository. (If
   you publish a copy of this project yourself, first tick **Template
   repository** under Settings > General so the button appears.)
2. Open the **Actions** tab of your new repository and enable workflows if
   GitHub asks. Repositories created from a template may start with Actions
   disabled.
3. Go to **Settings > Actions > General > Workflow permissions**, choose
   **Read and write permissions** and save. The workflow needs this to commit
   notes back to your repository.
4. Create a fine-grained personal access token scoped to that repository with
   **Contents: Read and write** permission.
5. Enter your repository and token in a compatible share client.

Mobile and desktop clients are planned. For now, submit a capture following
[SPEC.md](SPEC.md) and commit READY to try the workflow.

```text
 Share client ---> GitHub repository / inbox
                           |
                     GitHub Actions
                           |
                     Python extractors
                           |
                    notes/ + attachments/
```

Edit [snapvault.yml](snapvault.yml) to change output paths, filename patterns,
the attachment limit, cleanup behavior or templates. To use the Obsidian card
set template to templates/examples/obsidian-inbox-card.md.

Notes default to `{date}-{slug}.md`, for example
`2026-01-01-markdown.md`. The slug uses lowercase ASCII letters, digits
and hyphens. An empty slug uses the capture ID, and a filename collision
adds `-<id>` before the extension. Set `filename_pattern: "{id}.md"`
to retain ID-based filenames.

HTTP requests identify Snapvault with its installed version and project URL.
Set `user_agent` in snapvault.yml to override this header. When extraction
falls back to a link or minimal note, the reason appears in Actions warnings
and the note's `warnings` frontmatter list (`uyari` in the Obsidian card).

Templates support {{title}}, {{body}}, {{user_note}}, {{url}}, {{id}},
{{created_at}}, {{source_type}}, {{platform}}, {{attachments}},
{{attachment_urls}}, {{metadata}}, {{warnings}}, {{source_section}} and {{files_section}}.
Append _yaml to a field to render its value safely in YAML frontmatter.

Run locally with Python 3.11 or newer:

```sh
pip install .
python -m snapvault process --repo-root . --dry-run
python -m snapvault process
```

## Security

Captures and remote content are untrusted. Snapvault renders structured
content with escaped text and validated links. Use a Markdown viewer with
HTML and URL sanitization, especially when enabling extensions. See
[SECURITY.md](SECURITY.md) for the threat model and remaining limitations.

See [CONTRIBUTING.md](CONTRIBUTING.md) for development. MIT licensed.
