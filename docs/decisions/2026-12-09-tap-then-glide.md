# A tapped word followed directly by a glide (audit A2-03)

2026-12-09. David: "If it will improve my typing and make my spell check better, then yes, merge it."

Tapping `teh` and then gliding `quick` with no Space between gave `teh quick`: only Space and punctuation
ended a word, so the tapped word was never corrected, counted as used or learned.

Now the glide ends it (`KeyboardManager.endTappedWordBeforeGlide`) with what Space does (`endOfWord`): the
correction, or else the word is counted, learned and checked as a hand fix, and then given the capital its
language insists on (`i` → I).

## What had to change for it to work

A first version was taken out of PR 63 after review. The three reasons, and what this version does:

- When the glide is written, the strip already holds the glide's other readings, and the corrector refused to
  work a word out while it does. `NlpManager.getAutoCommitCandidateBeforeGlide` works the tapped word's
  suggestions out directly (same 120 ms budget as a fast Space) and never reads the strip.
- A glide keeps its readings in the strip by holding back exactly one suggestion refresh. The correction is a
  second write, so its refresh used the hold up and the glide's readings were wiped. `NlpManager.letHoldPass`
  names the text endings of that in-between step (the corrected word, with or without its space); a refresh
  for such a text does not use the hold up. After one second the pass ends, so a hold can never be left
  standing to swallow a later key's suggestions.
- The capital is written through the composing word (`finalizeComposingText`), the same write a correction
  uses, so the keyboard's copy of the text is right when the glide is written behind it.

## Rules

- Only a word whose every letter was a tap, standing at the cursor with nothing selected. Not a glided, picked,
  pasted or dictated word, a word an undo has just put back, a text shortcut waiting for its Space, or anything
  in a password, incognito-learning or correction field (those follow the same rules as Space).
- The ↶ chip for the correction is shown behind the glided word (`armUndoBehindGlide`). A tap puts the typed
  word back, leaves the glided word, blocks the correction in that spot and counts the typed word as the
  user's. Backspace does not take this correction back: after a glide it is meant for the glided word.
- No ↶ chip for the tapped word when the glide has an undo of its own: a My correction of the glided word
  (its chip is shown instead) or a glide that Backspace can shorten (`needed` → `need`).
- The "+ word" chip for an unknown tapped word is not shown, because the strip belongs to the glided word by
  then; the word still gets its sighting, so it is learned after three as usual.

## Not verified here

The keyboard service has no test harness and the app only builds in CI, so this was checked by reading and by
two review rounds, not by running it. To try on the phone: the list in the PR description.
