# What TypeBetter learned (learning stats screen), stage 3

David, 2026-12-02: "How do I know if the auto improvement metrics we added are actually working?" At the time
the keyboard kept no record of how its corrections went. Stage 3 of "learn me better" (stages 1 and 2: PR #44
and PR #45) adds that record and a screen to read it.

## What is counted (LearningStats, counts only, per week, 12 weeks kept)

| Count | What it is |
|---|---|
| Words written | Every word finished as it stands, picked from the strip, or dictated (pure transcript). This is the base the other counts are compared with. |
| Fixed for you | Each change the keyboard made on its own: a silent Space correction, a next-word fix, or a My correction applied to a glide. |
| You undid | One of those taken back with Backspace. A glide shortened to the decoder's other choice does not count. |
| You fixed by hand | A finished word changed into another one by backspacing, gliding or a strip tap. |
| New fixes learned | A hand fix made twice that became a My correction (stage 1). |

Nothing is counted in these cases:
- incognito;
- password fields;
- verbatim fields;
- when word learning is off.

The counts are stored in `typebetter/learning-stats.tsv` on the phone. "Forget all learned words" clears them, together with the stage 2 word counts.

## The screen (Home → What TypeBetter learned; also in settings search)

- **This week:** the five counts, plus the undo rate (the share of its fixes that were undone).
- **Trend:** the undo rate of the last four weeks against the four weeks before. If either stretch has fewer than 10 automatic fixes, the screen says to keep typing.
- **Week by week:** the last 8 weeks that have any activity.
- **Learned from your own fixes:** each learned pair with the date it was learned. Tapping one opens My corrections. Below the list are the pairs seen once, which will be learned if the same fix happens again.
- **Your everyday words:** the 15 most used words that now lead in close calls, with their counts, and how many words have a lead in total.

Why undo rate and hand fixes per 100 words: these are the two signals that should fall as the keyboard learns.
