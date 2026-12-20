import pytest
import yaml

from snapvault.sanitize import yaml_value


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
