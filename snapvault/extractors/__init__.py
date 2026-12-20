"""Discover extractors by module name and priority."""

from importlib import import_module
from pkgutil import iter_modules


def extract(capture, ctx):
    modules = [import_module(f"{__name__}.{entry.name}") for entry in iter_modules(__path__)]
    for module in sorted(modules, key=lambda item: (getattr(item, "PRIORITY", 50), item.__name__)):
        if module.matches(capture):
            return module.extract(capture, ctx), module.__name__.rsplit(".", 1)[-1]
    raise ValueError("No extractor matches capture")
