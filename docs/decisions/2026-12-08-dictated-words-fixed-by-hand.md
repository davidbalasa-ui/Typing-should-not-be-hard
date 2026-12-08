# Dictated words fixed by hand teach dictation (learning engine, stage 3)

Date: 2026-12-08

## Problem

The speech model writes a name it does not know as something that sounds like it: `Naya` for Niah. Fixing
that by hand taught the keyboard nothing. Hand fixes are learned only when the two words are a slip apart
(`ManualFixes.isLearnablePair`: one edit under five letters, two from five), and a mishearing is usually
further than that, so the same word had to be fixed after every dictation unless the fix was typed into
My corrections by hand.

## Decision

The keyboard remembers, in memory and only for the current field, which words a dictation wrote
(`KeyboardManager.noteDictatedText`). When one of them is changed by hand into a word that sounds the same
(`ManualFixes.isHeardPair`: the same `SoundKey` the name fixer uses, at least three letters, at most three
apart in length), that counts as a hand fix like a slip does. The same fix twice within 30 days becomes a
learned My correction, said on the strip ("Learned", tap to undo), exactly as for typed slips.

From then on:

- Dictation: the heard word is replaced (`TranscriptFixer`), and because the correction points at a
  capitalised name, other spellings of the same sound are too (`HeardNameFixer`: Nia, Nyah → Niah).
- Typing and swipe: the same My correction applies there, as every My correction does.

A heard word that is a real word (`silos` for Xylos) is learned as an offer only, never swapped, in typing
and dictation alike: swapping it would break every sentence that is about silos. That rule is unchanged.

Typed text is not judged by ear: for typing, sounding alike is no sign of a slip. The one exception is a
typed word that a dictation also wrote in the same field (the keyboard keeps the words, not where they
stand); a real word can only ever become an offer this way, never a swap.

A word another correction writes (Naya → Niah), changed back by hand to a sound-alike (Niah → Nia, a
different person), is not learned as a correction against it when the two are further than a slip
apart. A slip apart (Kristin → Kristen) it is learned as for typed text, as before.

Only what was heard counts: a reworded or prompted text was written by a model, and the keyboard's own
boxes (search, translate) are left out.

## Limits

- The fix has to be made the way hand fixes are seen today: Backspace from the end of the word and retype,
  a tap on the strip, or a glide over it. Selecting the word and typing over it is not seen.
- Only in the keyboard's own field: a dictation from the floating button lands in a field the keyboard
  does not hold.
- The retyped word has to be finished with Space, a mark, Enter or a strip tap, and stand as typed: if
  autocorrect changes the new name, nothing is learned until it is taken back.
- A dictation that was auto-formatted or had a snippet appended is not remembered as dictated.
- Moving the cursor to the very start of the text forgets the dictated words, as it forgets hand edits.
- A dictation put back with Reinsert or from History, and a live preview edited before it is final, are not
  remembered as dictated.
- Nothing is kept once the field is left; a word fixed after coming back to a draft is judged by letters
  only.

## Review

Blind review (Fable, code-review high) on e8eb808: 2 medium, 2 low. Fixed: a dictated real word changed
into a name nothing knows yet (`silos` → Xylos) is now counted (as an offer); a word another correction
wrote is not learned against; only pure transcripts are remembered, not in the keyboard's own boxes;
hyphenated words are remembered by their parts. Answered here under Limits: no positions are kept, and
reinserted or preview-edited dictations are not remembered.

Second review on e54492c: 4 low. Fixed: the relaxed rule for a real word changed into an unknown one, and
keeping the capital, now apply only to a dictated word changed into one that sounds the same. Stated above: the slip-distance
exception and three more limits.
