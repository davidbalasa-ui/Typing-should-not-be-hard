# Count my everyday words (usage ranking), stage 2

David, 2026-12-03: autocorrect should learn him past 90 %. He wants it in stages, one PR merged per stage, and
each stage has to work for typing, swipe and dictation. Stage 1 (PR #44) learns his own hand fixes. This stage
counts the dictionary words he writes, so a close call leans his way.

## What is counted

- A word finished as it stands with Space, punctuation or Enter, whether typed or glided.
- A glided word that he moves on from while it still stands. It is held until then, so a misread glide he fixes is not counted.
- A word picked from the strip.
- The words of a dictation that reach the field. One dictation counts at most 3 uses of any one word.
- Only words the dictionary knows. Unknown words already have their own learning path (`learnTypedWord`).
- A word he later changes by hand loses a use again.

Nothing is counted in these cases:
- incognito;
- password fields;
- verbatim/correction fields;
- fields that asked for no suggestions;
- sensitive dictation fields;
- when word learning is switched off.

The counts stay on the phone, in `typebetter/word-usage.tsv` with a `.bak`. A count halves after 60 days without use. At most 5,000 words are kept. "Forget all learned words" clears the counts too.

## How the counts are used

`WordUsage.boostFor(uses)` works like this:
- With fewer than 3 uses, a word gets no lead.
- From 3 uses on, the lead is `0.45 × ln(1 + uses)`, capped at 1.5.
- The lead is in the corrector's log-score units, where a whole key of tap cost is 2.5.

The lead is applied in three places:
- **Typing.** It is added to the context score of the touch and string readings, and of completions. It is therefore part of the margin that the Space rules read (`allowsClearLead`, `allowsInContext`).
- **Swipe.** The glide decoder multiplies a word's weight by e^lead.
- **Dictation.** In the sound-alike name fixer, a word he uses counts as common, so it is never turned into a name.

## Measured (UsageRankingEvalTest, real decoder, shipped English list, no previous word)

- **"Got" writer:** for someone who writes "got" all day, `fot` reads as got. For someone who writes "and" all day, `abd` becomes "and" on Space.
- **Exactly typed words:** a word typed exactly is never outvoted, even by a neighbour used 10,000 times (got/for, abs/and, now/not).
- **Ordinary writer:** this is a Zipf profile in which roughly the 130 most common words have a lead. One-key slips on the 400 most common words are fixed 89.8 % → 91.3 % of 6,772, with 0 newly wrong. 2 of 25,381 German stand-ins change (ehe → she, hie → his).
- **Weights tried:**

  | Weight | Cap | Result |
  |---|---|---|
  | 0.25 | 1.0 | 90.9 %, but `abd` stayed a close call |
  | 0.35 | 1.5 | 91.2 %, `abd` still not swapped |
  | 0.45 | 2.0 | No better than 0.45 with cap 1.5 |

The overall gain is small on purpose: an everyday profile lifts every common word about equally. The real
gain is personal. The words *this* user writes, and that others don't, win his close calls.
