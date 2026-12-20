from snapvault.models import Note

PRIORITY = 100


def matches(capture):
    return capture["kind"] == "file"


def extract(capture, ctx):
    names = [item["name"] for item in capture["files"]]
    return Note(names[0] if names else "File capture", "", attachments=names)
