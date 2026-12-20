import pytest
import yaml

from snapvault.sanitize import escape_html, markdown, one_line, yaml_value


def roundtrip(value):
    return yaml.safe_load(f"v: {yaml_value(value)}\nw: 1\n")


@pytest.mark.parametrize("value", [
    "plain", "", "a: b", "- x", "# c", "---", "...", "'q'", '"d"', "a\nb", "a\r\nb", "\n",
    "\x85", "a\x85b", "\x7f", "a\x7fb", "\x00", "\x1b[0m", "\u2028", "\u2029", "\ufeff",
    "\x80\x9f", "ünï", "漢字", "\U0001f600", "yes", "null", "1e3", "0x1F", "~", "@x", "`y`",
    "trailing ", " leading", "tab\there", "{a: b}", "[1, 2]", "*alias", "&anchor", "!tag",
    "%dir", "a #b", "a, b", "x" * 5000, "\ud7ff\ue000\ufffd",
])
def test_yaml_scalars_roundtrip(value):
    assert roundtrip(value) == {"v": value, "w": 1}


def test_yaml_every_basic_character_roundtrips():
    for code in list(range(0x3000)) + [0x2028, 0xd7ff, 0xe000, 0xfeff, 0xfffd, 0x1f600]:
        value = f"a{chr(code)}b"
        try:
            assert roundtrip(value)["v"] == value, hex(code)
        except yaml.YAMLError as exc:  # pragma: no cover - failure message only
            raise AssertionError(f"U+{code:04X} did not serialize: {exc}") from exc


def test_yaml_output_is_a_single_line():
    for value in ["a\nb", "a\x85b", {"k": "x\ny"}, ["a\u2028b", "c"]]:
        assert "\n" not in yaml_value(value)


@pytest.mark.parametrize("value", [
    [], {}, ["a", "b: c"], {"author": "x\x85y", "n": 1, "ok": True, "none": None, "f": 1.5},
    {"nested": {"list": ["\x7f", "z"]}}, [1, 2, 3],
])
def test_yaml_containers_roundtrip(value):
    assert roundtrip(value)["v"] == value


def test_yaml_coerces_unknown_types_to_text():
    assert roundtrip({1: object, "p": ("a", "b")})["v"] == {"1": str(object), "p": ["a", "b"]}


@pytest.mark.parametrize("source,expected", [
    ("<script>x</script>", "&lt;script>x&lt;/script>"),
    ("a < b", "a &lt; b"),
    ("&lt;b&gt;", "&amp;lt;b&amp;gt;"),
    ("&#60;b&#x3e;", "&amp;#60;b&amp;#x3e;"),
    ("AT&T and a & b", "AT&T and a & b"),
])
def test_escape_html(source, expected):
    assert escape_html(source) == expected


@pytest.mark.parametrize("link", [
    "[a](javascript:alert(1))", "[a]( JaVaScRiPt:alert(1))", "[a](java&#x09;script:x)",
    "[a](&#106;avascript:x)", "[a](&Tab;javascript:x)", "![i](data:text/html;base64,AA)",
    "[a](<javascript:alert(1)>)", "[a](vbscript:x)", "[a](file:///etc/passwd)",
    "[a](javascript:alert(1) \"title\")", "[r]\n\n[r]: javascript:alert(1)",
    "[r]: <data:text/html,x>", "[r]:\n  javascript:x", r"[a](javascript\:x)",
    "[a](tel:+123)", "[a](\x01javascript:x)",
])
def test_unsafe_link_schemes_are_removed(link):
    cleaned = markdown(link).lower()
    assert "javascript" not in cleaned and "data:" not in cleaned
    assert "vbscript" not in cleaned and "file:" not in cleaned
    assert "#" in cleaned


@pytest.mark.parametrize("link", [
    "[a](https://example.org/x?y=(1))", "[a](http://example.org)", "[a](mailto:x@example.org)",
    "[a](relative/path.md)", "[a](#anchor)", "[a](../up.md)",
    "![i](attachments/a1b2c3d4/image.png)",
])
def test_safe_links_are_kept(link):
    assert markdown(link) == link


def test_markdown_and_one_line_combine_both_rules():
    assert markdown("<b>[a](javascript:x)</b>") == "&lt;b>[a](#)&lt;/b>"
    assert one_line("line one\n\n  line <i>two</i>\t[x](data:y)") == "line one line &lt;i>two&lt;/i> [x](#)"


@pytest.mark.parametrize("source", [
    "```python\nif a < b: print('<tag>')\n```",
    "`<tag>`", "<https://example.org>", "[a](<https://example.org>)", "&lt;b&gt;",
])
def test_markdown_syntax_preserved(source):
    assert markdown(source) == source


def test_invalid_link_syntax_cannot_preserve_raw_html():
    assert "<img" not in markdown("x](<img src=x onerror=alert(1)>)")
    assert "<img" not in markdown(r"\`<img src=x onerror=alert(1)>`")


def test_unsafe_autolink_is_escaped():
    assert markdown("<javascript:x@y>") == "&lt;javascript:x@y>"
