# A tapped word followed directly by a glide (audit A2-03)

2026-12-09. David: "If it will improve my typing and make my spell check better, then yes, merge it."

Tapping `teh` and then gliding `quick` with no Space between gave `teh quick`: only Space and punctuation
ended a word, so the tapped word was never corrected, counted as used or learned.

Now the glide ends it (`KeyboardManager.tappedWordBeforeGlide`) with what Space does: the correction, or else
the word is counted, learned and checked as a hand fix, and given the capital its language insists on
(`i` → I).

## How it is written

Two earlier versions failed review (one was taken out of PR 63, one was the first version of this PR). Both
wrote the correction as an edit of its own before the glide. That cannot work:

- A glide keeps its other readings in the strip by holding back exactly one suggestion refresh, and keeps its
  pending space (the space the next word gets) alive across exactly one update from the editor. A second edit
  means a second update: the readings were wiped and the next letter was glued onto the glided word.
- By the time the glide is written the strip already holds the glide's readings, and the corrector refused to
  work a word out while it does.

So this version writes nothing before the glide:

- `NlpManager.getAutoCommitCandidateBeforeGlide` works the tapped word's correction out directly (same 120 ms
  budget as a fast Space) and never reads the strip.
- The correction, or the capital, is handed to the glide's own edit: `EditorInstance.commitGesture(text,
  tappedWordAs)` rewrites the composing word and writes the space and the glided word in one batch with one
  expected content (`AbstractEditorInstance.commitTextRewritingComposing`). The editor reports one change, as
  for any glide.
- What Space would count for the correction (stats, the rule that made it, the provider's note) is counted
  after the write, and only if the text shows the rewrite happened (`noteTappedWordRewritten`).
- A rule saved while a glide's readings are showing (a hand fix learned from the tapped word) no longer
  refreshes the strip (`NlpManager`, the `PersonalWords.changes` collector).

## Rules

- Only a word whose every letter was a tap, standing at the cursor with nothing selected. Not a glided, picked,
  pasted or dictated word, a word an undo has just put back, a text shortcut waiting for its Space, or anything
  in a password, incognito-learning or correction field (those follow the same rules as Space).
- The ↶ chip for the correction is shown behind the glided word (`armUndoBehindGlide`). A tap puts the typed
  word back, leaves the glided word (still owed its space), blocks the correction in that spot and counts the
  typed word as the user's; going on from there counts as keeping it, as after any chip undo. Backspace does
  not take this correction back: after a glide it is meant for the glided word.
- No ↶ chip for the tapped word when the glide has an undo of its own: a My correction of the glided word
  (its chip is shown instead) or a glide that Backspace can shorten (`needed` → `need`).
- No ↶ chip either for a capital alone (`i` → `I`, a name): case-only changes never get one.
- A hand fix of the tapped word is learned, but its "Learned" / "Always change?" chip is not shown, for the
  same reason as the next point; the rule is listed on "What TypeBetter learned".
- The "+ word" chip for an unknown tapped word is not shown, because the strip belongs to the glided word by
  then; the word still gets its sighting, so it is learned after three as usual.

- Cost: every tap-then-glide waits up to 120 ms for the tapped word's suggestions, as a fast Space does.

## Blind review

First round: not ready. The separate edit lost the glide's pending space and, for a capital, the keyboard's
copy of the text; the strip hold could be fooled by a glided word ending like the corrected one. All three go
with the single edit. Also fixed: the chip undo re-anchors what is remembered about the glided word and
re-arms its space; a kept chip undo counts; a learned hand fix does not wipe the glide's readings; a text
shortcut is left alone.

Second round: the single edit itself was found sound. Fixed in the undo behind the glide: it is written as one
edit too (`EditorInstance.restoreBehindGesture`), so the glided word keeps its pending space; what is
remembered about the glided word moves with the text instead of being dropped or counted early; the glided
word is not judged as a typed one at the next Space; "left standing" is counted only where the chip is shown.
Where no space is due between the two words (a language written without spaces) the tapped word is not ended
at all.

Third round: no blocker. Fixed: a chip undo of the same length (`teh` for `the`) is not reported by the app,
so the keyboard no longer waits for an update there (the pending space ended at the wrong moment after a tap
elsewhere in the text); the fallback undo no longer follows the glided word against old text; the tapped word
is rewritten even where a My correction turns the glide into a symbol and no space is due; a rewrite is
counted only if the editor's own text shows it. Left open, to watch on the phone: an app that ignores
composing-region calls (some web views) could duplicate text, as it already can for ordinary typing.

## Not verified here

The keyboard service has no test harness and the app only builds in CI, so this was checked by reading and by
three review rounds, not by running it. To try on the phone: the list in the PR description.
