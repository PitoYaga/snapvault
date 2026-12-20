from html.parser import HTMLParser

from snapvault.models import Note

PRIORITY = 100


class ArticleParser(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.title = []
        self.parts = []
        self.main = []
        self.stack = []
        self.hidden = {"script", "style", "nav", "footer", "header", "aside", "noscript"}
        self.void = {"area", "base", "br", "col", "embed", "hr", "img", "input",
                     "link", "meta", "param", "source", "track", "wbr"}

    def handle_starttag(self, tag, attrs):
        if tag not in self.void:
            self.stack.append(tag)
        if tag in {"p", "div", "section", "article", "main", "br", "li", "h1", "h2", "h3"}:
            self.add("\n\n" + ({"li": "- ", "h1": "# ", "h2": "## ", "h3": "### "}.get(tag, "")))

    def handle_endtag(self, tag):
        if tag in self.stack:
            index = len(self.stack) - 1 - self.stack[::-1].index(tag)
            del self.stack[index:]
        if tag in {"p", "div", "li", "h1", "h2", "h3"}:
            self.add("\n\n")

    def add(self, value):
        if self.hidden.intersection(self.stack) or "head" in self.stack:
            return
        self.parts.append(value)
        if "article" in self.stack or "main" in self.stack:
            self.main.append(value)

    def handle_data(self, data):
        if "title" in self.stack:
            self.title.append(data)
        else:
            self.add(" ".join(data.split()) + " " if data.strip() else " ")


def matches(capture):
    return capture["kind"] == "url"


def extract(capture, ctx):
    url = capture["url"]
    try:
        parser = ArticleParser()
        parser.feed(ctx.get(url).text)
        body = "\n\n".join(
            " ".join(part.split()) for part in "".join(parser.main or parser.parts).split("\n\n")
            if part.strip()
        )
        return Note("".join(parser.title).strip() or url, body or f"[Open article]({url})")
    except (OSError, ValueError, KeyError, TypeError, AttributeError):
        return Note(url, f"[Open article]({url})")
