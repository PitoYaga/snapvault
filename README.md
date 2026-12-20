# snapvault

Save shared links, text and files to your own GitHub repository as Markdown
notes. GitHub Actions runs the extractor on ready captures. No server required.

## Setup

1. Select **Use this template** on GitHub to create your own repository.
2. Create a fine-grained personal access token scoped to that repository with
   **Contents: Read and write** permission.
3. Enter your repository and token in a compatible share client.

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

Templates support {{title}}, {{body}}, {{user_note}}, {{url}}, {{id}},
{{created_at}}, {{source_type}}, {{platform}}, {{attachments}},
{{attachment_urls}}, {{metadata}}, {{source_section}} and {{files_section}}.
Append _yaml to a field to render its value safely in YAML frontmatter.

Run locally with Python 3.11 or newer:

```sh
pip install .
python -m snapvault process --repo-root . --dry-run
python -m snapvault process
```

See [CONTRIBUTING.md](CONTRIBUTING.md) for development. MIT licensed.
