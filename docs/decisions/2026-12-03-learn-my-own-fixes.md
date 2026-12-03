# The keyboard learns the fixes you make yourself

David, 2026-12-03: "if it's a close call and it changes it, I'm going to correct it… it should still learn me
better." Stage 1 of three (then everyday-word counts, then a learning stats screen), each merged on its own;
each must work for typing, swipe and dictation.

## Before

Undoing an autocorrect taught the keyboard to leave a word alone. A fix made by hand taught it nothing:
backspacing into `nof` and writing `not`, or tapping `not` in the strip, left `nof` a close call next time.

## Decision

- **What counts as your fix.** A finished word changed into another word at the same spot: backspaced into
  (or deleted) and retyped or glided again, then finished with Space or punctuation; or replaced by a tap on
  the suggestion strip (also a word still being typed). Read from the editor, so typed, glided and dictated
  words count alike. A word the corrector swapped in is not your statement and is not counted; when you
  fix a word the corrector wrote (`nof` swapped to `now`, you write `not`), the pair is what you typed
  (`nof` → not). A word is tied to the text in front of it, so another field or a jump elsewhere never
  matches.
- **Not learned:** a glide the decoder read wrong (`now` for a glided `not`: not your slip, and learning it
  would put `not` first whenever you type `now`); a longer word tapped while still typing (`ther` → their is
  finishing the word); a real word changed into one no dictionary or My words knows (taking back a
  correction). A capital that came only from a sentence start is dropped (`Nof` → `Not` is nof → not); a
  name keeps its capital. Enter counts as finishing the word, like Space.
- **Only slips** (`ManualFixes.isLearnablePair`): single words, at most one letter longer or shorter, one
  edit apart up to 4 letters and two from 5 letters (a letter changed, added, dropped or two swapped). Not a
  completion (`trav` → travel), a cut-off ending (`cats` → cat), a rewrite (`cat` → dog) or a change of case.
- **Twice, then learned.** The same pair twice within 30 days (an older count starts over) becomes a My correction marked "Learned from your own fixes"
  (`Source.LEARNED`). A typo no dictionary knows (`nof`) is swapped from then on; a real word or one of My
  words typed by mistake (`fox` → fix) is only put first in the strip. Counts live in `personal-rules.json`
  (`manualFixCounts` and `manualFixSeen`, added fields with defaults, so older files load as they are).
- **Everywhere at once.** Learned fixes are ordinary My corrections, so Space, glide and dictation transcripts
  all apply them, through the paths that already apply your own.
- **Says so, undoable.** The strip shows "Learned · nof → not · tap to undo" when it happens. The tap removes
  only that learned fix (no Never change: the chip sits where the next word's prediction goes, and a stray
  tap must not switch off ordinary autocorrect for the pair). Your own fixes and Never change entries
  are never overruled.
- **Never learned** in password fields, incognito, correction boxes, or with word learning off.
