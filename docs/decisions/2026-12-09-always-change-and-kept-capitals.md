# "Always change?" and capitals that are taken back (learning stage 5)

2026-12-09.

## "Always change fox to fix?"

When the user fixes the same slip by hand twice, the keyboard learns it as a My correction. If the slip is a
real word (`fox` typed for fix), the correction is only offered from then on (`FixMode.SUGGEST`), because
changing a real word every time breaks the sentences where it was meant. Until now this happened silently
behind a "Learned" chip, and the only way to make it automatic was to edit the entry in My words.

Now a question chip is shown at that moment: **Always change?** with `fox → fix` under it
(`StripOffer.AlwaysChange`, from `StripOffers.afterLearned`), next to the "Learned, tap to undo" chip, which
still takes the learned correction back.

- A tap on the question makes that learned correction automatic (`PersonalRules.withLearnedFixAlways`), in
  typing, glide and dictation. The strip then shows "Will always change, tap to undo", so a stray tap is one
  tap from being taken back (to offered only; what was learned stays). It stays a learned correction: two kept undos forget it (stage 1, `confirmUndo`), and each
  spot where it is undone with the ↶ chip is left alone.
- No tap: it stays offered only, as before.
- With Auto-correct switched off nothing typed is changed by itself, so the question is not asked, except
  for a dictated word: dictations are fixed whatever that switch says.
- A slip that is not a word (`teh`) is learned outright and keeps the "Learned, tap to undo" chip.
- Typing, glide and dictation share this: hand fixes of typed, glided and dictated words all pass through
  `PersonalWords.onManualFix`, and an automatic correction is applied on all three.

## A capital that is taken back and kept

The keyboard writes names, places and days with a capital (`david` → David, PR 61). Backspace takes the capital
back, and since PR 61 the word then stays lower case until the keyboard restarts. Nothing lasting was learned.

Now the second time the same capital is taken back and kept, within 60 days, the word is left as typed for good:
a learned Never change entry (`PersonalRules.confirmCapitalKept`, `KEEP_CASE_AFTER = 2`).

- It is listed on "What TypeBetter learned" with the other corrections TypeBetter stopped making, and one tap
  there takes it back.
- Because the word already stays lower case for the rest of the session after the first time, the second time
  comes after the keyboard has restarted.
- Saved under the word without a possessive ending: `david's` follows `david`.
- A correction the user wrote or imported themselves is never switched off this way. One from the starter pack
  or learned from hand fixes goes with the entry and comes back when the entry is removed.
- Nothing is saved in incognito, password or correction fields, or with word learning off.
- Dictation is not affected: there the speech model decides capitals, and the keyboard's own capital is only
  written for typed and glided words.
- The pronoun `i` → I is not part of this.

## Tests

`KeptUndoTest`: the two-step capital rule, its 60-day window, the question chip and the switch to automatic.

## Blind review (2026-12-09)

Six findings, fixed: a kept capital no longer removes the user's own correction; the learned correction can
still be taken back from the strip; a tap on the question is followed by an undo chip; taking the lasting
rule back works without restarting the keyboard; no question with Auto-correct off; examples use a name the
keyboard really capitalises.

Second round, no blocking bug; fixed: the question is asked for a dictated word with Auto-correct off; the chip
after a yes takes only the answer back; a capitals-only Never change entry can be edited and saved in My words.
Answered, not changed: in the first seconds after the keyboard starts, before the saved rules are read, a kept
capital can be remembered for the session as well as saved, so taking the saved rule back then shows only after
a restart; two deliberate take-backs within 60 days are enough for a capital (nothing weighs them against
capitals left standing), because each is a Backspace straight after the capital plus typing on, and the entry
is listed where one tap removes it.
