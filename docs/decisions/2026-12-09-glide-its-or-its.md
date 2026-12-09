# A glide picks `its` or `it's` by the word in front (audit A2-07)

2026-12-09. Asked for by David: "check for other improvements" to typing and spell check.

## What was wrong

A glide never passes through the apostrophe key, so `its` and `it's` are one path. The glide decoder ranks by
shape and by how common a word is. The two are equally common in the word list (253 each) and `it's` stands
first, so **`its` could never be glided**.

## What happens now

- `GlideTwins` (pure, `ime/nlp/latin`): when the glide's best reading is `it's` or `its`, the pair table is
  asked how often each was written after the word in front. The other spelling is written only if it was seen
  there at least 3 times as often (`RATIO`). The table holds only pairs seen 12 times or more, in two
  apostrophe spellings, so a spelling it lacks counts as seen 22 times (`UNSEEN`), not never: 66 sightings are
  needed against silence.
- Not after a word that often starts a clause (since, than, after, all, about, given, before, as, because,
  if, when, that, but, and ...: `GlideTwins.CLAUSE_STARTERS`). The table is headline-heavy and says `its`
  there; in everyday writing `since it's raining` and `after it's done` are as likely.
- The decoder's own choice becomes the first alternative in the strip, one tap away.
- Nothing changes without a word in front, on thin evidence, or on a close call (`and its` 2,810 against
  `and it's` 2,097).
- Wiring: `GlideTypingManager.showSuggestions` (a glide about to be written, not a preview) asks
  `KeyboardManager.glideReadingsInContext`, which asks `NlpManager.glideTwinNow` (any other word is answered
  on the spot; this pair waits 60 ms at most) and `LatinLanguageProvider.glideTwinFor`. English only. Not in
  a correction box or a password field, not in the keyboard's own search and translate boxes, not with
  Auto-correct, suggestions or the strip itself off, and not where a Never change rule says never to change
  the decoder's spelling into the other one.

Examples from the shipped table: `in` + glide gives `its` (2,781 to 54); also after of, to, for, on, with,
from, at, by. After think, that, when, but, because, if, and: `it's` as before.

## Only this pair

The same rule over all 646 pairs of words that differ by apostrophes alone (`were`/`we're`, `well`/`we'll`,
`years`/`year's`) was built first and taken back after review. The pair table is web text, short on questions
and long on headlines: it wrote `where we're you` (72 `where we're` to 14 `where were`) and `the show's` for
`the shows`. For those pairs the decoder has a basis, the commoner word, and is usually right. For `its` and
`it's` it has none.

## Measured

`GlideTwinsEvalTest`, every sighting of the two in the pair table (49,358): the right spelling for **26 %**
before (every `its` was wrong), **77 %** now; **0.22 %** made wrong (`it's` after a word that mostly takes
`its`, e.g. `in it's`). The table judges its own pairs, so this is the size of the effect, not a promise.

## Covers

Glide only, by design. Typing already restores apostrophes by context (PR 35) and the next-word check
(PR 37); dictation gets its spelling from the speech model.

## Limits

- Only the word directly in front is read. `the dog wagged its tail`: `wagged its` is not in the table, so
  `it's` is written and `its` is the alternative in the strip.
- Tapping the decoder's spelling back in the strip teaches nothing yet. A Never change rule for the pair
  stops the swap.
- A word tapped right before the glide is read as typed, before its own correction, so nothing changes there.

## Blind review

First round, fixed: a pair missing from the table was counted as never seen, so 12 sightings always won; the
keyboard's own search boxes were judged by the app's text; Auto-correct off and Never change rules were
ignored; an error reading the editor could drop the glide; every glide waited on a background hop.

Second round: the rule over all pairs rewrote correct words (see "Only this pair"), so it was narrowed to the
one pair. Also fixed: no swap with the suggestion strip off (the other spelling could not be got back); the
floor for an unseen pair covers both apostrophe spellings; words outside the pair never leave the typing
thread.

Third round: no other word can be swapped, nothing is dropped or doubled. Fixed: no swap after words that
often start a clause (see above), none with the strip hidden. Answered, not changed: the swap has no ↶ chip
of its own (the other spelling is the first alternative in the strip); the preview while gliding still shows
the decoder's spelling; an `its` or `it's` glide may wait up to 60 ms, like the next-word check on Space.

## Not verified here

The rule and its numbers run as tests (6 of 6 pass locally). The wiring into the glide was checked by reading
and review, not on a phone. To try: type `in`, glide `its`; type `I think`, glide `its`.
