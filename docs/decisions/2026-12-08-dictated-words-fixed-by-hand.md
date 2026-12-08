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

A typed word is never judged by ear: for typing, sounding alike is no sign of a slip (`there` / `their`).

## Limits

- The fix has to be made the way hand fixes are seen today: Backspace from the end of the word and retype,
  a tap on the strip, or a glide over it. Selecting the word and typing over it is not seen.
- Only in the keyboard's own field: a dictation from the floating button lands in a field the keyboard
  does not hold.
- Nothing is kept once the field is left; a word fixed after coming back to a draft is judged by letters
  only.
