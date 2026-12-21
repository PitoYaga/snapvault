# Good first issues

The current dedicated URL extractors handle YouTube and X. Other URLs use the
HTML article fallback. Each new extractor should follow the
[contributor guide](../CONTRIBUTING.md), include an anonymized fixture, and test
matching, successful extraction and fallback offline.

## Hacker News story metadata

- Why: item pages currently use generic HTML extraction, which misses structured story metadata.
- Files: new `snapvault/extractors/hackernews.py`, `tests/test_hackernews.py` and JSON fixture.
- Done when: `news.ycombinator.com/item?id=123` fetches
  `https://hacker-news.firebaseio.com/v0/item/123.json`, extracts `title`, `by`
  and optional `url`, and falls back for deleted, malformed or unavailable items.
  See the [HN API reference](https://github.com/HackerNews/API#items).

## GitHub repository summaries

- Why: generic HTML includes repository navigation and may miss the description.
- Files: new `snapvault/extractors/github.py`, `tests/test_github.py` and JSON fixture.
- Done when: public `github.com/owner/repo` URLs produce a title and description
  from public repository metadata. Issue and file URLs still go to generic extraction.

## Spotify track metadata

- Why: generic HTML often lacks readable music metadata.
- Files: new `snapvault/extractors/spotify.py`, `tests/test_spotify.py` and JSON fixture.
- Done when: public `open.spotify.com/track/...` URLs use public oEmbed metadata
  for a title and link, with an offline fallback test. Albums and playlists are out of scope.

## Wikipedia introduction

- Why: the existing article extractor saves the full readable article. A brief summary
  would make encyclopedia captures easier to browse.
- Files: new `snapvault/extractors/wikipedia.py`, `tests/test_wikipedia.py` and fixture.
- Done when: English Wikipedia article URLs produce the title and introductory
  paragraphs, and other Wikipedia paths retain the generic fallback.

## Skip decorative article images

- Why: the HTML parser currently produces an image link for every visible `img`
  with a source, including decorative spacers with an explicitly empty alt attribute.
- Files: `snapvault/extractors/article.py`, `tests/test_extractors.py`.
- Done when: an image with `alt=""` is omitted from extracted article content,
  while descriptive images and local attachment links still render as before.

## Recognize Reddit post URLs

- Why: Reddit posts currently use generic HTML extraction, which may return a login prompt.
- Files: new `snapvault/extractors/reddit.py`, `tests/test_reddit.py` and fixture.
- Done when: public `www.reddit.com/r/.../comments/...` URLs yield the post title
  and subreddit when metadata is available; blocked requests produce a link and warning.
