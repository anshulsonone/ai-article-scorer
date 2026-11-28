# ai-article-scorer

[![CI](https://github.com/anshulsonone/ai-article-scorer/actions/workflows/ci.yml/badge.svg)](https://github.com/anshulsonone/ai-article-scorer/actions/workflows/ci.yml)

This is the scoring step from InfoRead, a long-form writing platform I'm working on. When someone submits an article,
it gets a score out of 100, and that score decides whether it gets published. I pulled the pipeline out into its own
project so it can be run and tested without the rest of the backend.

![screenshot](docs/screenshot.png)

It works without an API key. In that mode it uses simple rule-based stand-ins for the AI calls, so you can see how
the pipeline behaves. If you set `OPENAI_API_KEY`, it makes real calls to `text-embedding-3-small` and `gpt-4o-mini`.

## What it checks

The checks run in this order, cheapest first, so obvious problems stop the pipeline before anything costs money:

1. **Have we seen this exact text before?** If so, reuse the earlier results. Editors autosave a lot, so this
   matters.
2. **Is it the author's own article again?** Not plagiarism, but it shouldn't be published twice.
3. **Originality.** Embed the text and compare it against everything already published by other people. Above
   0.92 cosine similarity it's treated as a duplicate and the pipeline stops there.
4. **Quality.** Readability, structure, clarity and grammar, graded by the model.
5. **Spam.** Model first, with a heuristic fallback if that fails.
6. **Does it read as AI-written?** Asked 3 times at a higher temperature, and I take the median. One run on its
   own was too noisy to trust.

Then:

```
score = 0.50 * quality + 0.25 * originality + 0.25 * (100 - spam)
```

50 or more gets published. Under 65, the author gets an email with suggestions.

One thing I went back and forth on was how to handle AI-written text. I ended up deciding that sounding like AI on
its own shouldn't cost you anything, because a lot of clean human writing gets flagged. Where it does matter is
when the article is *also* unoriginal, which usually means someone ran another person's article through ChatGPT.
In that case originality is averaged with the "human" score, and that pulls the total down.

## Failure handling

- If the embedding or originality check fails, the article isn't scored at all and gets retried later. I didn't
  want an outage to let copies through as "original".
- If the quality call fails, it falls back to a neutral 50, so an author isn't punished for our outage.
- Every model call records an estimated cost, and the demo shows it per stage.

## Running it

```bash
./mvnw spring-boot:run                          # offline mode
OPENAI_API_KEY=sk-... ./mvnw spring-boot:run    # real model calls
```

Open http://localhost:8080 and click through the samples: a personal essay, AI-style filler, an AI rewrite of
someone else's article, spam, a wall of text, a near-duplicate, and an author resubmitting their own article.

## Tests

`./mvnw test` runs 31 tests. They cover the scoring formula, every sample, the cache, the failure behaviour above,
and the OpenAI client, which is tested against a small fake HTTP server so no real key is needed.

## Notes

- The offline heuristics are only there so the demo runs without a key. They aren't a substitute for the real
  models and I wouldn't use them to judge real writing.
- In production the published corpus is a paged Firestore scan and approved articles go out in a nightly batch.
  Here it's all in memory.
- The paragraph-level copy check that runs before this is in
  [winnow-plagiarism-detector](https://github.com/anshulsonone/winnow-plagiarism-detector).
