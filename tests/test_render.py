from pathlib import Path

import pytest

from snapvault.render import (
    CodeBlock,
    Heading,
    Link,
    ListBlock,
    Paragraph,
    Quote,
    Text,
    render_blocks,
)


@pytest.mark.parametrize("source", [
    "`x\n- [a](javascript:alert(1))\n`",
    "`\n# x\n<img src=x onerror=alert(1)>\n`",
    "> [x]: javascript:alert(1)\n\n[tick][x]",
    "- [x]: javascript:alert(1)\n\n[tick][x]",
    "    <img src=x onerror=alert(1)>",
    "1. heading\n===\n---\n+ item",
])
def test_plain_text_cannot_create_markdown_blocks_or_links(source):
    result = render_blocks([Paragraph([Text(source)])])
    assert "<" not in result
    assert "](" not in result
    assert "javascript:" not in result
    assert not any(line.startswith(("    ", "#", ">", "-", "+", "1.", "="))
                   for line in result.splitlines())


@pytest.mark.parametrize("url", [
    "javascript:alert(1)", "data:text/html,x", "java\tscript:x", "https://",
    "https://user:pass@example.org", "https://example.org\\@evil.org",
])
def test_invalid_link_becomes_text(url):
    assert render_blocks([Paragraph([Link("click", url)])]) == "click"


def test_structured_golden():
    result = render_blocks([
        Heading(2, [Text("Title")]),
        Paragraph([Link("a [link]", "https://example.org/?a=1&b=2")]),
        ListBlock([[Paragraph([Text("item")])], [Paragraph([Text("second")])]]),
        Quote([Paragraph([Text("quote")])]),
        CodeBlock("if x < y:\n    print(````)", "python"),
    ])
    assert result == (Path(__file__).parent / "fixtures/render-structured.md").read_text().rstrip("\n")


def test_literal_golden():
    result = render_blocks([Paragraph([Text("`x\n- [a](javascript:alert(1))\n`")])])
    assert result == (Path(__file__).parent / "fixtures/render-literal.md").read_text().rstrip("\n")


def test_size_limit_keeps_fence_closed():
    result = render_blocks([CodeBlock("x" * 300_000)])
    assert result.endswith("```\n\n(Content truncated.)")
    assert len(result) < 201_000


def test_total_budget_stops_at_safe_boundary():
    blocks = [CodeBlock("x" * 199_999) for _ in range(12)]
    result = render_blocks(blocks)
    assert result.endswith("```\n\n(Content truncated.)")
    assert result.count("```") == 20
    assert len(result) < 2_001_000


def test_valid_links_and_invalid_links_have_expected_count():
    result = render_blocks([Paragraph([
        Link("web", "https://example.org/path"),
        Text(" and "),
        Link("email", "mailto:person@example.org"),
        Text(" and "),
        Link("unsafe", "javascript:x"),
    ])])
    assert result.count("](<") == 2
    assert "javascript:" not in result
    assert "unsafe" in result
