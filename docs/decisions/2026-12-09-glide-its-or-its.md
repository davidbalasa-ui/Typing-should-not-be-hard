# A glide picks `its` or `it's` by the word in front (audit A2-07)

2026-12-09. Asked for by David: "check for other improvements" to typing and spell check.

## What was wrong

A glide never passes through the apostrophe key, so `its` and `it's` are one path. So are `were` and `we're`,
`well` and `we'll`, `years` and `year's`: 646 groups in the English word list. The glide decoder ranks by
shape and by how common a word is. `it's` and `its` are equally common in the list and `it's` stands first,
so **`its` could never be glided**; `we're` and `we'll` always lost to `were` and `well`.

## What happens now

- `GlideTwins` (pure, `ime/nlp/latin`): when the glide's best reading has another spelling that differs by
  apostrophes alone, the pair table is asked how often each was written after the word in front. The other
  spelling is written only if it was seen there at least 3 times as often (`RATIO`). The table holds only
  pairs seen 12 times or more, so a pair it lacks counts as seen 11 times (`UNSEEN`), not never: the other
  spelling needs 33 sightings against silence. The decoder's own choice
  becomes the first alternative in the strip, one tap away.
- Nothing changes without a word in front, for a pair the table never saw, or on a close call (`and its`
  2,810 against `and it's` 2,097).
- Wiring: `GlideTypingManager.showSuggestions` (a glide about to be written, not a preview) asks
  `KeyboardManager.glideReadingsInContext`, which asks `NlpManager.glideTwinNow` (60 ms at most) and
  `LatinLanguageProvider.glideTwinFor`. English only, as the pair table is. Not in a correction box or a
  password field, not in the keyboard's own search and translate boxes, not with Auto-correct off, and not
  where a Never change rule (or a ↶ block after that word) names the two spellings.

Examples from the shipped table: `in` + glide gives `its` (2,781 to 54); `think` + glide gives `it's` (809 to
0); `if` + glide gives `we're` (121 to 0); `they` + glide stays `were`; `as` + glide stays `well`.

## Measured

`GlideTwinsEvalTest`, every twin in the pair table weighted by how often it is written after each word
(573,861 sightings): the right spelling for **89.4 %** before, **96.6 %** now; **0.24 %** made wrong (the
rarer spelling after a word that mostly takes the other one, e.g. `in it's`). The table judges its own pairs,
so this is the size of the effect, not a promise, and it cannot see a swap made on a pair the table lacks
(which is why thin evidence is not acted on).

The counts are compared directly, not through `RealWordModel`: that model mixes in how common each word is on
its own, which is right before rewriting a typed word and too cautious here (it left `if were` standing).

## Covers

Glide only, by design. Typing already restores apostrophes by context (PR 35) and the next-word check
(PR 37); dictation gets its spelling from the speech model.

## Limits

- Only the word directly in front is read. `the dog wagged its tail`: `wagged its` is not in the table, so
  the decoder's choice (`it's`) stands there. The alternative is in the strip.
- A word the user uses a lot can still outrank its twin in the decoder; the rule then starts from that word.

- Tapping the decoder's spelling back in the strip teaches nothing yet; the same glide after the same word
  is spelled by the table again. A Never change rule for the pair stops it.
- A word tapped right before the glide is read as typed, before its own correction (`fi` + glide is not
  judged as `if`), so nothing is changed there.
- `year's` in place of `years` has no one-Backspace shortening to `year`.

## Blind review

First round, fixed: a pair missing from the table was counted as never seen, so 12 sightings always won
(287 of 477 possible swaps rested on that); the keyboard's own search boxes were judged by the app's text;
Auto-correct off and Never change rules were ignored; an error reading the editor could drop the glide; every
glide waited on a background hop although only a few hundred words can have a twin.

## Not verified here

The rule and its numbers run as tests. The wiring into the glide was checked by reading and review, not on a
phone. To try: type `in`, glide `its`; type `I think`, glide `its`.
