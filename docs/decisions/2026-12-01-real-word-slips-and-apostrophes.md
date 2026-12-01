# Slips onto real words, missing apostrophes, and fixes when typing fast

David, 2026-12-01: "It didnt catch can when typed cam, ans didn't auto add an apostrophy." Then: "I don't want
individual fixes want real concrete fixes."

## Causes

- **`cam` → can, `ans` → and.** Both are words in en.json (204 and 175), so the ordinary corrector never
  judges them (`mayCorrect` needs an unknown word). The only rule for a known word, `ContextualFixes.realWordFix`,
  refused any word at 170 or more, and also needed the table to have seen the replacement at least 30 times
  after the previous word. Most previous words (`typed`, any rarer word) are not in the 150,000-pair table at
  all, so nothing could ever be fixed after them.
- **`didnt` → didn't.** The rule for this existed (a hand-kept list of 39 bare contractions), but Space only
  swaps what the suggestion strip holds *for that word*. When Space comes before the strip has caught up (fast
  typing, the first words after the word list loads), only My corrections were applied, so the word stood.
  The list itself was also a one-off: `ill`, `well`, `id`, `lets` were never fixed, wherever they stood.

## Decision

One general model, `RealWordModel`: how likely a word is after the previous one, from the word list (en.json's
log-scale frequency, 0.1 natural-log units per point) and the bigram table, with the part of each previous
word's followers that fell below the table's cut-off estimated from how many different followers it has
(Witten–Bell style, 400 per follower).

- **Slips onto real words** (`ContextualFixes.realWordFix`): every typed word under frequency 230 is compared
  with each dictionary word one neighbouring key away (freq 170+). The neighbour is offered when it is e^3
  (20×) likelier after the previous word, and swapped on Space at Balanced when e^6 (400×) likelier, or e^4.5
  (90×) when the table knows nothing about the previous word (then only the word list speaks: can is 150× as
  common as cam). Aggressive: e^4.5 / e^3.5. Cautious: offered only. Unchanged guards: a pair the table has
  ever seen is never touched; My words, learned words and words of another keyboard language are never
  touched; a capitalised word after another word is only offered. New guard: two spellings (`s`/`z`) or two
  endings of one word (`denies`/`denied`) are not slips.
- **Apostrophes** (`ContextualFixes.mayRestoreContraction`): the hand-kept list is gone. Any bare spelling with
  exactly one more common apostrophe form is swapped when that form is e^2 (7×) likelier after the previous
  word, at every strength as the old list was (so Cautious now also takes `think ill` → I'll, which the
  old list never did); always when the bare spelling is not a word. `'s` forms only when the apostrophe
  form is the more common spelling (`thats`, `todays`; not `states`, `years`). So `think ill` → I'll, but
  `very ill`, `we were`, `of its` and a sentence that opens with `Well` stay.
- **Space before the strip** (`NlpManager.getAutoCommitCandidate`): when the strip is not the typed word's,
  the word's suggestions are worked out then, off the typing thread, and Space waits up to 120 ms for them.
  Past that the word stands as before. My corrections still apply either way. Not after a glide: the glided
  word was chosen by the glide, so it is not run through the typing corrections.

## Measured (`RealWordEvalTest`, shipped en.json and bigram table)

Held out: each pair is judged with itself removed from the table (the table cannot vouch for the pair being
tested); pairs seen 30 times or fewer; weighted by how often they occur.

```
                                           wrong swaps (typed right)   slips onto real words fixed
real-word, table knows the previous word        0.19 %                       57.7 %
real-word, previous word unknown                0.33 %                       66.4 %
  …of which after rarer words (freq < 225)      0.14 %                       71.4 %
apostrophes (83,214 contractions)               0 of 264 real words          93.6 % restored
```

Pairs the table has seen are never changed (0 of all of them). The old ceiling test (every rare word after 20
common words, mostly not English) went from 1 % to 4.6 % because far more words are judged now; it stays as a
ceiling under 5 %. David's starter-pack words: the model alone would take 5 of 148 (`eben`, `grog`, `hp`, `mcp`,
`tsx`); in the keyboard they are My words, which no correction touches.

Review (blind, 2026-12-01) found `sour lime` → like and `salty lime` → like: an unknown previous word leaves
only the word list, which favours the common neighbour. Kept on purpose: measured over every pair after a
rarer word, that costs 0.14 % of correctly typed words and fixes 71 % of slips; Backspace undoes it.
The 0.14 % hides the table for pairs it does hold; previous words it never had are rarer still, so the
real figure there is probably somewhat higher.

## Not done

- Slips that add or drop a letter onto another real word (`then`/`the`): only neighbouring-key substitutions.
- Using the *next* word (`ans didn't` would be certain once `didn't` is typed): Space decides before it exists.
