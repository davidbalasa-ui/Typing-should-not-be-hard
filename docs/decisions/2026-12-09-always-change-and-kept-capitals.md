# "Always change?" and capitals that are taken back (learning stage 5)

2026-12-09.

## "Always change fox to fix?"

When the user fixes the same slip by hand twice, the keyboard learns it as a My correction. If the slip is a
real word (`fox` typed for fix), the correction is only offered from then on (`FixMode.SUGGEST`), because
changing a real word every time breaks the sentences where it was meant. Until now this happened silently
behind a "Learned" chip, and the only way to make it automatic was to edit the entry in My words.

Now the chip shown at that moment is a question: **Always change?** with `fox → fix` under it
(`StripOffer.AlwaysChange`, chosen by `StripOffers.afterLearned`).

- A tap makes that learned correction automatic (`PersonalRules.withLearnedFixAlways`). It stays a learned
  one, so two kept undos take it back again (stage 1, `confirmUndo`), and each spot where it is undone with the
  ↶ chip is left alone.
- No tap: it stays offered only, as before.
- A slip that is not a word (`teh`) is learned outright and keeps the "Learned, tap to undo" chip.
- Typing, glide and dictation share this: hand fixes of typed, glided and dictated words all pass through
  `PersonalWords.onManualFix`, and an automatic correction is applied on all three.

## A capital that is taken back and kept

The keyboard writes names, places and days with a capital (`mark` → Mark, PR 61). Backspace takes the capital
back, and since PR 61 the word then stays lower case until the keyboard restarts. Nothing lasting was learned.

Now the second time the same capital is taken back and kept, within 60 days, the word is left as typed for good:
a learned Never change entry (`PersonalRules.confirmCapitalKept`, `KEEP_CASE_AFTER = 2`).

- It is listed on "What TypeBetter learned" with the other corrections TypeBetter stopped making, and one tap
  there takes it back.
- Because the word already stays lower case for the rest of the session after the first time, the second time
  comes after the keyboard has restarted.
- Saved under the word without a possessive ending: `mark's` follows `mark`.
- Nothing is saved in incognito, password or correction fields, or with word learning off.
- Dictation is not affected: there the speech model decides capitals, and the keyboard's own capital is only
  written for typed and glided words.
- The pronoun `i` → I is not part of this.

## Tests

`KeptUndoTest`: the two-step capital rule, its 60-day window, the question chip and the switch to automatic.
